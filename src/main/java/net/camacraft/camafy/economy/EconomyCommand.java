package net.camacraft.camafy.economy;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.UsernameCache;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /camafy money}: staff commands to look at and change balances through {@link Economy} (whichever economy is
 * in use), for testing and for mending. No command for players: paying each other and looking at one's own balance
 * belong to the economy mod.
 * <ul>
 * <li>{@code /camafy money}: which economy is in use, its currency, the stand-in's folder
 *     ({@code camafy.command.money}, level 2).</li>
 * <li>{@code /camafy money <player> [balance]}: the player's balance (the same permission).</li>
 * <li>{@code /camafy money <player> give|take|set <amount> [detail]} ({@code camafy.command.money.change}, level 3):
 *     a change with the reason {@code camafy:staff}, the staff member's name and the detail.</li>
 * </ul>
 * A player is named by their name (online, or as the server last knew it) or their UUID; nobody is looked up at Mojang.
 */
final class EconomyCommand {

    private EconomyCommand() {}

    static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> money = Commands.literal("money")
                .requires(Permissions.require("camafy", "command.money", 2))
                .executes(c -> info(c.getSource()));
        RequiredArgumentBuilder<CommandSourceStack, String> player = Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getServer().getPlayerList().getPlayerNamesArray(), b))
                .executes(c -> balance(c.getSource(), StringArgumentType.getString(c, "player")))
                .then(Commands.literal("balance").executes(c -> balance(c.getSource(), StringArgumentType.getString(c, "player"))));
        for (String what : new String[] {"give", "take", "set"}) {
            player.then(Commands.literal(what).requires(Permissions.require("camafy", "command.money.change", 3))
                    .then(Commands.argument("amount", LongArgumentType.longArg(0))
                            .executes(c -> change(c, what, ""))
                            .then(Commands.argument("detail", StringArgumentType.greedyString())
                                    .executes(c -> change(c, what, StringArgumentType.getString(c, "detail"))))));
        }
        money.then(player);
        // merged into /camafy (Brigadier joins nodes of the same name), which CamafyCommands registers too
        d.register(Commands.literal("camafy").then(money));
    }

    private static int info(CommandSourceStack source) {
        if (!EconomyConfig.enabled()) return fail(source, "The economy is switched off ([economy] enabled in camafy-common.toml).");
        EconomyProvider p = Economy.provider();
        if (p == null) return fail(source, "There is no economy: no economy mod has registered and the stand-in is off ([economy] standIn).");
        StringBuilder out = new StringBuilder("Economy: " + p.id() + " (" + p.currencySingular() + ", " + p.currencyPlural() + ")");
        if (p == StandInEconomy.INSTANCE && StandInEconomy.onStorage()) {
            // 0.1.98: on the shared storage
            Path dir = StandInEconomy.directory();
            out.append("\nCamafy's stand-in keeps the balances on the shared storage (").append(net.camacraft.camafy.storage.Storage.mode().id())
                    .append(" mode, ").append(net.camacraft.camafy.storage.Storage.describe()).append("), namespace ").append(StandInEconomy.NAMESPACE)
                    .append("; the ledger is in ").append(dir == null ? "?" : dir.toAbsolutePath());
        } else if (p == StandInEconomy.INSTANCE) {
            Path dir = StandInEconomy.directory();
            out.append("\nCamafy's stand-in keeps the balances in ").append(dir == null ? "?" : dir.toAbsolutePath());
        }
        source.sendSuccess(() -> Component.literal(out.toString()), false);
        return 1;
    }

    /** A player by name (online, or as the server last knew it) or UUID; null with a message when nobody fits. */
    @Nullable
    private static UUID who(CommandSourceStack source, String name) {
        ServerPlayer online = source.getServer().getPlayerList().getPlayerByName(name);
        if (online != null) {
            StandInEconomy.NAMES.put(online.getUUID(), online.getGameProfile().getName());
            return online.getUUID();
        }
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException ignored) {
            // a name
        }
        for (Map.Entry<UUID, String> e : UsernameCache.getMap().entrySet()) {
            if (name.equalsIgnoreCase(e.getValue())) {
                StandInEconomy.NAMES.putIfAbsent(e.getKey(), e.getValue());
                return e.getKey();
            }
        }
        fail(source, "No player " + name + " is known on this server (a UUID works too).");
        return null;
    }

    private static int balance(CommandSourceStack source, String name) {
        UUID id = who(source, name);
        if (id == null) return 0;
        answer(source, Economy.balance(id), r -> name + " has " + Economy.format(r.balance()) + ".");
        return 1;
    }

    private static int change(CommandContext<CommandSourceStack> c, String what, String detail) {
        CommandSourceStack source = c.getSource();
        String name = StringArgumentType.getString(c, "player");
        long amount = LongArgumentType.getLong(c, "amount");
        UUID id = who(source, name);
        if (id == null) return 0;
        EconomyReason reason = EconomyReason.of("camafy", "camafy:staff", source.getTextName() + (detail.isBlank() ? "" : ": " + detail));
        CompletableFuture<EconomyResult> f = switch (what) {
            case "give" -> Economy.deposit(id, amount, reason);
            case "take" -> Economy.withdraw(id, amount, reason);
            default -> Economy.set(id, amount, reason);
        };
        answer(source, f, r -> switch (what) {
            case "give" -> "Gave " + name + " " + Economy.format(amount) + "; they have " + Economy.format(r.balance()) + ".";
            case "take" -> "Took " + Economy.format(amount) + " from " + name + "; they have " + Economy.format(r.balance()) + ".";
            default -> name + " has " + Economy.format(r.balance()) + " now.";
        });
        return 1;
    }

    /**
     * Tells the source the answer once it comes, on the server thread. From the console or RCON the answer also goes to
     * the log (0.1.98): it comes after the command returned, when RCON no longer listens.
     */
    private static void answer(CommandSourceStack source, CompletableFuture<EconomyResult> future, java.util.function.Function<EconomyResult, String> ok) {
        boolean log = !(source.getEntity() instanceof ServerPlayer);
        future.thenAccept(r -> source.getServer().execute(() -> {
            String line;
            if (r.ok()) {
                line = ok.apply(r);
                source.sendSuccess(() -> Component.literal(line), true);
            } else if (r.status() == EconomyResult.Status.INSUFFICIENT_FUNDS) {
                line = "Refused: they have only " + Economy.format(r.balance()) + ".";
                fail(source, line);
            } else {
                line = "The economy answered " + r.status() + (r.message().isEmpty() ? "" : ": " + r.message()) + ".";
                fail(source, line);
            }
            if (log) net.camacraft.camafy.Camafy.LOGGER.info("[Camafy] [money] {}", line);
        }));
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message).withStyle(ChatFormatting.RED));
        return 0;
    }
}
