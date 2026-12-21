package net.camacraft.camafy.chat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code /ch}: the one chat channel command (0.1.65; every channel since 0.1.152). {@code /ch} shows the player's channel
 * and the ones they can use, {@code /ch <channel>} picks the channel their chat goes to, {@code /ch <channel> <text>}
 * says one line there without switching, {@code /ch hide|show <channel>} for a channel a player may hide (CamaCraft
 * Social's global and staff), {@code /ch cycle} moves to the next one they can use (Camafy's channel key sends it).
 * The channels are Camafy's (talk, shout, faction, team) and every {@link ChatChannels.Extra} a mod adds; each channel
 * appears only to players who may talk on it ({@code <mod>.channel.<id>.send}), so a staff channel never shows in
 * another player's completion. The host's one-line commands ({@code [chat] shortcuts}, {@code /g <text>}) are
 * registered here too, each offered under the same rule. Server-side only (a vanilla client types it).
 */
final class ChatCommand {
    private ChatCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("ch").executes(ctx -> show(ctx.getSource().getPlayerOrException()));
        root.then(Commands.literal("cycle").executes(ctx -> cycle(ctx.getSource().getPlayerOrException())));
        if (ChatChannels.extras().stream().anyMatch(ChatChannels.Extra::hideable)) {
            root.then(Commands.literal("hide").then(hideable(true)));
            root.then(Commands.literal("show").then(hideable(false)));
        }
        // one argument for every channel, its suggestions the channels the player can use now: a channel they can't
        // (staff for a player, faction without one) never shows in their completion, and typed anyway it says why
        root.then(Commands.argument("channel", StringArgumentType.word())
                .suggests((ctx, b) -> {
                    List<String> ids = new ArrayList<>();
                    ServerPlayer p = ctx.getSource().getPlayer();
                    if (p != null) for (String id : ChatChannels.allIds()) if (ChatChannels.usable(p, id)) ids.add(id);
                    return SharedSuggestionProvider.suggest(ids, b);
                })
                .executes(ctx -> pick(ctx.getSource().getPlayerOrException(), channelArg(ctx), false))
                .then(Commands.argument("message", MessageArgument.message()).executes(ctx -> say(ctx, channelArg(ctx)))));
        d.register(root);
    }

    /**
     * The host's one-line commands ({@code [chat] shortcutCommands}), registered after every other mod's commands, each
     * offered only to players who can use its channel. A name another mod's command has already is never shared: the
     * shortcut is left out, with one warning naming the mod that owns that command.
     */
    static void registerShortcuts(CommandDispatcher<CommandSourceStack> d) {
        for (Map.Entry<String, String> s : ChatChannels.shortcuts().entrySet()) {
            String channel = s.getValue();
            com.mojang.brigadier.tree.CommandNode<CommandSourceStack> existing = d.getRoot().getChild(s.getKey());
            if (existing != null) {
                net.camacraft.camafy.Camafy.LOGGER.warn("[Camafy] the chat shortcut /{} (for {}) is left out: /{} is a command of {}; name the shortcut otherwise in [chat] shortcutCommands",
                        s.getKey(), channel, s.getKey(), ownerOf(existing));
                continue;
            }
            d.register(Commands.literal(s.getKey()).requires(src -> ChatChannels.mayUse(src, channel))
                    .then(Commands.argument("message", MessageArgument.message()).executes(ctx -> say(ctx, channel))));
        }
    }

    /** The mod a command comes from: the one whose jar holds the class of its first command found, else its package. */
    static String ownerOf(com.mojang.brigadier.tree.CommandNode<CommandSourceStack> node) {
        Object command = null;
        java.util.ArrayDeque<com.mojang.brigadier.tree.CommandNode<CommandSourceStack>> todo = new java.util.ArrayDeque<>(List.of(node));
        for (int seen = 0; command == null && !todo.isEmpty() && seen < 64; seen++) {
            var n = todo.poll();
            command = n.getCommand();
            todo.addAll(n.getChildren());
        }
        if (command == null) return "another mod";
        String cls = command.getClass().getName();
        int lambda = cls.indexOf("$$");
        if (lambda > 0) cls = cls.substring(0, lambda);
        String path = cls.replace('.', '/') + ".class";
        try {
            for (var mod : net.minecraftforge.fml.ModList.get().getMods()) {
                java.nio.file.Path p = mod.getOwningFile().getFile().findResource(path);
                if (p != null && java.nio.file.Files.exists(p)) return mod.getModId() + " (" + mod.getDisplayName() + ")";
            }
        } catch (RuntimeException e) {
            // the class's package says enough
        }
        int dot = cls.lastIndexOf('.');
        return dot > 0 ? cls.substring(0, dot) : cls;
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> hideable(boolean hide) {
        return Commands.argument("channel", StringArgumentType.word())
                .suggests((ctx, b) -> {
                    List<String> ids = new ArrayList<>();
                    ServerPlayer p = ctx.getSource().getPlayer();
                    if (p != null) for (ChatChannels.Extra x : ChatChannels.extras()) {
                        if (x.hideable() && ChatChannels.mayRead(p, x.id())) ids.add(x.id());
                    }
                    return SharedSuggestionProvider.suggest(ids, b);
                })
                .executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    ChatChannels.Extra x = ChatChannels.extra(StringArgumentType.getString(ctx, "channel"));
                    if (x == null || !x.hideable() || !ChatChannels.mayRead(p, x.id())) {
                        p.sendSystemMessage(Component.translatableWithFallback("camafy.chat.not_hideable",
                                "That channel can't be hidden.").withStyle(ChatFormatting.RED));
                        return 0;
                    }
                    x.setHidden(ctx.getSource(), p, hide);
                    return 1;
                });
    }

    private static int show(ServerPlayer player) {
        String active = LocalChat.activeId(player);
        MutableComponent out = Component.translatableWithFallback("camafy.chat.now", "You chat on %s.",
                ChatChannels.displayName(active)).withStyle(ChatFormatting.GRAY);
        List<Component> usable = new ArrayList<>();
        for (String id : ChatChannels.allIds()) {
            ChatChannel c = ChatChannel.byId(id);
            if (c != null && c != ChatChannel.TALK && !ChatConfig.localChat()) continue;
            if (ChatChannels.maySend(player, id) && ChatChannels.available(player, id)) usable.add(ChatChannels.displayName(id));
        }
        if (!usable.isEmpty()) {
            MutableComponent list = Component.empty();
            for (int i = 0; i < usable.size(); i++) {
                if (i > 0) list.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
                list.append(usable.get(i));
            }
            out.append("\n").append(Component.translatableWithFallback("camafy.chat.usable", "Your channels: %s.", list)
                    .withStyle(ChatFormatting.GRAY));
        }
        if (ChatConfig.localChat()) {
            out.append("\n").append(Component.translatableWithFallback("camafy.chat.ranges",
                    "Talk reaches %s blocks, shout %s (once every %s s); faction and team reach their members anywhere.",
                    ChatConfig.talkRange(), ChatConfig.shoutRange(), ChatConfig.shoutCooldownSeconds()).withStyle(ChatFormatting.GRAY));
            StringBuilder prefixes = new StringBuilder();
            for (ChatChannel c : ChatChannel.values()) {
                String p = ChatConfig.prefix(c);
                if (p.isEmpty()) continue;
                if (prefixes.length() > 0) prefixes.append(", ");
                prefixes.append(p).append(" ").append(c.label().toLowerCase(java.util.Locale.ROOT));
            }
            if (prefixes.length() > 0) {
                out.append("\n").append(Component.translatableWithFallback("camafy.chat.prefixes",
                        "One message elsewhere: start it with %s.", prefixes.toString()).withStyle(ChatFormatting.GRAY));
            }
        }
        out.append("\n").append(Component.translatableWithFallback("camafy.chat.pick2",
                "/ch <channel> to talk there, /ch <channel> <text> for one line.").withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(out);
        return 1;
    }

    private static int pick(ServerPlayer player, String id, boolean actionBar) throws CommandSyntaxException {
        Component why = refusal(player, id);
        if (why != null) {
            player.sendSystemMessage(why.copy().withStyle(ChatFormatting.RED));
            return 0;
        }
        LocalChat.setActive(player, id);
        Component line = Component.translatableWithFallback("camafy.chat.picked", "You now chat on %s.", ChatChannels.displayName(id))
                .withStyle(ChatFormatting.GRAY);
        // a client with the per-channel chat shows the channel's tab picked: the line goes above the hotbar there
        if (actionBar || ChatTabs.shows(player)) player.displayClientMessage(line, true);
        else player.sendSystemMessage(line);
        return 1;
    }

    /** The channel typed, as its id ({@code Global} is {@code global}). */
    private static String channelArg(CommandContext<CommandSourceStack> ctx) {
        String typed = StringArgumentType.getString(ctx, "channel");
        ChatChannel c = ChatChannel.byId(typed);
        if (c != null) return c.id();
        ChatChannels.Extra x = ChatChannels.extra(typed);
        return x != null ? x.id() : typed.toLowerCase(java.util.Locale.ROOT);
    }

    /** Why the player can't use the channel {@code id} now, or null. */
    private static Component refusal(ServerPlayer player, String id) {
        if (ChatChannel.byId(id) == null && ChatChannels.extra(id) == null) {
            return Component.translatableWithFallback("camafy.chat.no_channel", "There is no channel named %s: /ch lists yours.", id);
        }
        ChatChannel c = ChatChannel.byId(id);
        if (c != null && c != ChatChannel.TALK && !ChatConfig.localChat()) {
            return Component.translatableWithFallback("camafy.chat.off", "Local chat is off on this server: chat reaches everyone.");
        }
        if (!ChatChannels.maySend(player, id)) {
            return Component.translatableWithFallback("camafy.chat.no_send", "You can't talk in %s.", ChatChannels.displayName(id));
        }
        if (!ChatChannels.available(player, id)) {
            if (c == ChatChannel.FACTION) return Component.translatableWithFallback("camafy.chat.no_faction_pick", "You're in no faction.");
            if (c == ChatChannel.TEAM) return Component.translatableWithFallback("camafy.chat.no_team_pick", "You're in no team or party.");
            return Component.translatableWithFallback("camafy.chat.unavailable", "%s isn't open to you here.", ChatChannels.displayName(id));
        }
        ChatChannels.Extra x = ChatChannels.extra(id);
        if (x != null && x.hidden(player)) {
            return Component.translatableWithFallback("camafy.chat.hidden", "You've hidden %s: /ch show %s to use it.",
                    ChatChannels.displayName(id), id);
        }
        return null;
    }

    private static int say(CommandContext<CommandSourceStack> ctx, String id) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        Component why = refusal(player, id);
        ChatChannels.Extra x = ChatChannels.extra(id);
        if (why == null && x != null) why = x.refusal(player);
        if (why != null) {
            source.sendFailure(why);
            return 0;
        }
        ChatChannel c = ChatChannel.byId(id);
        MessageArgument.resolveChatMessage(ctx, "message", m -> {
            if (x != null) x.say(source, m);
            else LocalChat.sayOn(player, c, m);
        });
        return 1;
    }

    private static int cycle(ServerPlayer player) throws CommandSyntaxException {
        List<String> ids = new ArrayList<>();
        for (String id : ChatChannels.allIds()) {
            ChatChannel c = ChatChannel.byId(id);
            if (c != null && c != ChatChannel.TALK && !ChatConfig.localChat()) continue;
            if (ChatChannels.maySend(player, id) && ChatChannels.available(player, id)) {
                ChatChannels.Extra x = ChatChannels.extra(id);
                if (x == null || !x.hidden(player)) ids.add(id);
            }
        }
        if (ids.isEmpty()) return 0;
        int at = ids.indexOf(LocalChat.activeId(player));
        return pick(player, ids.get((at + 1) % ids.size()), true);
    }
}
