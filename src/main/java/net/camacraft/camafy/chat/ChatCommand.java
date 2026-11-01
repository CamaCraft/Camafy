package net.camacraft.camafy.chat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /ch}: a player's local chat channel. {@code /ch} shows it and the prefixes, {@code /ch talk|shout|faction|team}
 * picks one, {@code /ch cycle} moves to the next one the player can use (Camafy's client key sends it). Permission 0,
 * server-side only (a vanilla client types it). Since 0.1.65.
 */
final class ChatCommand {
    private ChatCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("ch").executes(ctx -> show(ctx.getSource().getPlayerOrException()));
        for (ChatChannel c : ChatChannel.values()) {
            if (!c.pickable()) continue;
            root.then(Commands.literal(c.id()).executes(ctx -> pick(ctx.getSource().getPlayerOrException(), c, false)));
        }
        root.then(Commands.literal("cycle").executes(ctx -> cycle(ctx.getSource().getPlayerOrException())));
        d.register(root);
    }

    private static int show(ServerPlayer player) {
        if (!ChatConfig.localChat()) {
            player.sendSystemMessage(Component.translatableWithFallback("camafy.chat.off",
                    "Local chat is off on this server: chat reaches everyone.").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        MutableComponent out = Component.translatableWithFallback("camafy.chat.now", "You chat on %s.",
                LocalChat.channelOf(player).displayName()).withStyle(ChatFormatting.GRAY);
        out.append("\n").append(Component.translatableWithFallback("camafy.chat.ranges",
                "Talk reaches %s blocks, shout %s (once every %s s); faction and team reach their members anywhere.",
                ChatConfig.talkRange(), ChatConfig.shoutRange(), ChatConfig.shoutCooldownSeconds()));
        StringBuilder prefixes = new StringBuilder();
        for (ChatChannel c : ChatChannel.values()) {
            String p = ChatConfig.prefix(c);
            if (p.isEmpty()) continue;
            if (prefixes.length() > 0) prefixes.append(", ");
            prefixes.append(p).append(" ").append(c.label().toLowerCase(java.util.Locale.ROOT));
        }
        if (prefixes.length() > 0) {
            out.append("\n").append(Component.translatableWithFallback("camafy.chat.prefixes",
                    "One message elsewhere: start it with %s.", prefixes.toString()));
        }
        out.append("\n").append(Component.translatableWithFallback("camafy.chat.pick",
                "Pick a channel: /ch talk, shout, faction, team, or /ch cycle."));
        player.sendSystemMessage(out);
        return 1;
    }

    private static int pick(ServerPlayer player, ChatChannel channel, boolean actionBar) throws CommandSyntaxException {
        if (!ChatConfig.localChat()) return show(player);
        if (!LocalChat.available(player, channel)) {
            player.sendSystemMessage(Component.translatableWithFallback(channel == ChatChannel.FACTION ? "camafy.chat.no_faction_pick"
                            : "camafy.chat.no_team_pick",
                    channel == ChatChannel.FACTION ? "You're in no faction." : "You're in no team or party.").withStyle(ChatFormatting.RED));
            return 0;
        }
        LocalChat.setChannel(player, channel);
        Component line = Component.translatableWithFallback("camafy.chat.picked", "You now chat on %s.", channel.displayName())
                .withStyle(ChatFormatting.GRAY);
        if (actionBar) player.displayClientMessage(line, true);
        else player.sendSystemMessage(line);
        return 1;
    }

    private static int cycle(ServerPlayer player) throws CommandSyntaxException {
        if (!ChatConfig.localChat()) return show(player);
        ChatChannel c = LocalChat.channelOf(player);
        for (int i = 0; i < ChatChannel.values().length; i++) {
            c = c.next();
            if (LocalChat.available(player, c)) return pick(player, c, true);
        }
        return pick(player, ChatChannel.TALK, true);
    }
}
