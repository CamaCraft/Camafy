package net.camacraft.camafy.clientmods;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * {@code /clientmods} (permission 3, 0.1.77): {@code refused [count]} lists the clients Camafy refused since the server
 * started, newest first ({@link RefusalLog}; the whole record is {@code logs/camafy-refused-clients.log}), and
 * {@code mods <player>} shows the mod ids an online player's client reported in Forge's handshake.
 */
public final class ClientModsCommand {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);

    private ClientModsCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("clientmods").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.clientmods", 3));
        root.then(Commands.literal("refused")
                .executes(ctx -> refused(ctx, 10))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, RefusalLog.KEPT))
                        .executes(ctx -> refused(ctx, IntegerArgumentType.getInteger(ctx, "count")))));
        root.then(Commands.literal("mods")
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(ClientModsCommand::mods)));
        dispatcher.register(root);
    }

    private static int refused(CommandContext<CommandSourceStack> ctx, int count) {
        List<RefusalLog.Entry> entries = RefusalLog.recent(count);
        CommandSourceStack src = ctx.getSource();
        if (entries.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No client has been refused since the server started (the whole record is logs/"
                    + RefusalLog.FILE + ")."), false);
            return 0;
        }
        src.sendSuccess(() -> Component.literal(entries.size() + " refused client(s), newest first (the whole record is logs/"
                + RefusalLog.FILE + "):"), false);
        for (RefusalLog.Entry e : entries) {
            src.sendSuccess(() -> Component.literal(TIME.format(e.time()) + "  " + e.summary() + "  [" + e.address() + "]"), false);
        }
        return entries.size();
    }

    private static int mods(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        List<String> mods = ClientMods.clientMods(player);
        CommandSourceStack src = ctx.getSource();
        if (mods == null) {
            src.sendSuccess(() -> Component.literal(player.getGameProfile().getName() + "'s connection carries no Forge handshake data."), false);
            return 0;
        }
        String list = String.join(", ", mods.stream().sorted().toList());
        src.sendSuccess(() -> Component.literal(player.getGameProfile().getName() + "'s client reports " + mods.size() + " mod(s): " + list), false);
        return mods.size();
    }
}
