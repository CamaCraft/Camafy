package net.camacraft.camafy.storage;

import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.camacraft.camafy.servers.ServerNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * {@code /camafy storage} (0.1.98), for staff:
 * <ul>
 * <li>{@code /camafy storage [status]}: the mode and why, where the records are kept, whether that answers and how fast,
 *     every namespace with its number of records; on the hub, what each member uses ({@code camafy.command.storage},
 *     level 2).</li>
 * <li>{@code /camafy storage test}: a write, read, add, refused add, refused stale write and delete of a test record,
 *     each timed (the same permission).</li>
 * <li>{@code /camafy storage migrate ...}: copies every record from one store to another, or a folder of JSON files into
 *     a namespace ({@code camafy.command.storage.migrate}, level 4); see {@link StorageMigration}.</li>
 * </ul>
 * The answers come when the store has answered. From the console and RCON they also go to the server's log, where they
 * can be read after the command returned.
 */
final class StorageCommand {

    private StorageCommand() {}

    static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> storage = Commands.literal("storage")
                .requires(Permissions.require("camafy", "command.storage", 2))
                .executes(c -> status(c.getSource()))
                .then(Commands.literal("status").executes(c -> status(c.getSource())))
                .then(Commands.literal("test").executes(c -> test(c.getSource())))
                .then(Commands.literal("migrate").requires(Permissions.require("camafy", "command.storage.migrate", 4))
                        .executes(c -> fail(c.getSource(), "migrate <from> <to> [--namespace <ns>] [--overwrite] [--dry-run], or migrate --from-folder <path> --namespace <ns> [--to <store>]; a store is current, local, local:<path>, database or network"))
                        .then(Commands.argument("what", StringArgumentType.greedyString())
                                .suggests((c, b) -> suggest(b))
                                .executes(c -> migrate(c.getSource(), StringArgumentType.getString(c, "what")))));
        // merged into /camafy (Brigadier joins nodes of the same name), which CamafyCommands registers too
        d.register(Commands.literal("camafy").then(storage));
    }

    private static CompletableFuture<Suggestions> suggest(SuggestionsBuilder b) {
        String typed = b.getRemaining();
        int cut = typed.lastIndexOf(' ') + 1;
        SuggestionsBuilder last = b.createOffset(b.getStart() + cut);
        String word = typed.substring(cut);
        List<String> options = new ArrayList<>(StorageMigration.stores());
        options.addAll(List.of("--from-folder", "--namespace", "--to", "--overwrite", "--dry-run"));
        if (typed.contains("--namespace ") && typed.endsWith("--namespace " + word)) options = new ArrayList<>(Storage.namespaces());
        for (String o : options) if (o.startsWith(word)) last.suggest(o);
        return last.buildFuture();
    }

    // ------------------------------------------------------------------ answers

    /** A line to the source on the server thread, and to the log for the console and RCON. */
    private static void say(CommandSourceStack source, String line, boolean bad) {
        if (!(source.getEntity() instanceof ServerPlayer)) Camafy.LOGGER.info("[Camafy] [storage] {}", line);
        source.getServer().execute(() -> {
            if (bad) source.sendFailure(Component.literal(line).withStyle(ChatFormatting.RED));
            else source.sendSuccess(() -> Component.literal(line), false);
        });
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message).withStyle(ChatFormatting.RED));
        return 0;
    }

    // ------------------------------------------------------------------ status

    private static int status(CommandSourceStack source) {
        if (!Storage.enabled()) {
            say(source, "Shared storage: switched off ([storage] enabled in camafy-common.toml, or -Dcamafy.storage=false).", true);
            return 0;
        }
        StorageMode mode = Storage.mode();
        StringBuilder head = new StringBuilder("Shared storage: " + mode.id() + " mode (" + Storage.modeReason() + ").");
        head.append(" Kept in ").append(Storage.describe()).append('.');
        ServerNetwork.Role role = ServerNetwork.role();
        if (role != ServerNetwork.Role.NONE) {
            head.append(" Network: ").append(role == ServerNetwork.Role.HUB ? "this is the hub" : "member '" + ServerNetwork.thisServer() + "' of hub '" + ServerNetwork.hubServer() + "'")
                    .append(ServerNetwork.connected() ? ", linked" : ", link down").append('.');
        }
        say(source, head.toString(), false);
        say(source, "Registered here: " + String.join(", ", Storage.namespaces()) + ". Cached: " + Storage.cachedCount() + " records."
                + (role != ServerNetwork.Role.NONE ? " Change notices heard: " + Storage.noticesHeard() + "." : ""), false);
        Storage.info().thenAccept(info -> {
            if (!info.ok()) {
                say(source, "Not reachable (" + info.status() + "): " + info.message(), true);
                return;
            }
            StringJoiner counts = new StringJoiner(", ");
            info.counts().forEach((ns, n) -> counts.add(ns + " " + n));
            say(source, "Reachable: " + info.backend() + " answered in " + info.millis() + " ms. Records: " + (info.counts().isEmpty() ? "none yet" : counts.toString()) + ".", false);
        });
        if (role == ServerNetwork.Role.HUB) {
            Map<String, Set<String>> members = StorageServe.declared();
            StringJoiner m = new StringJoiner("; ");
            members.forEach((server, ns) -> m.add(server + ": " + String.join(", ", ns)));
            say(source, "The hub has answered " + StorageServe.served() + " storage requests since it started. Members' namespaces: "
                    + (members.isEmpty() ? "none told yet" : m.toString()) + ".", false);
        }
        return 1;
    }

    // ------------------------------------------------------------------ test

    private record Step(String name, long micros, StorageResult result) {
    }

    private static int test(CommandSourceStack source) {
        if (!Storage.enabled()) return fail(source, "Shared storage is switched off.");
        String server = ServerNetwork.thisServer();
        String key = "test-" + (server.isEmpty() ? "server" : server) + "-" + Long.toHexString(ThreadLocalRandom.current().nextLong() & 0xffffffffL);
        String ns = Storage.TEST_NAMESPACE;
        String where = Storage.describe();
        JsonObject value = new JsonObject();
        value.addProperty("by", server.isEmpty() ? "this server" : server);
        value.addProperty("written", System.currentTimeMillis());
        List<Step> steps = new ArrayList<>();
        long total = System.nanoTime();
        timed("write", steps, () -> Storage.put(ns, key, value, 0))
                .thenCompose(r -> !r.ok() ? stop(r) : timed("read", steps, () -> Storage.get(ns, key)))
                .thenCompose(r -> !r.exists() || !r.record().getString("by", "").equals(value.get("by").getAsString())
                        ? stop(r.ok() ? new StorageResult(StorageResult.Status.FAILED, r.record(), "the record read isn't the one written", null) : r)
                        : timed("add", steps, () -> Storage.add(ns, key, "n", 5, 0)))
                .thenCompose(r -> !r.ok() || r.record().getLong("n", -1) != 5 ? stop(r.ok() ? new StorageResult(StorageResult.Status.FAILED, r.record(), "5 added to nothing isn't 5", null) : r)
                        : timed("add below the floor", steps, () -> Storage.add(ns, key, "n", -10, 0)))
                .thenCompose(r -> r.status() != StorageResult.Status.BELOW_FLOOR ? stop(new StorageResult(StorageResult.Status.FAILED, r.record(), "taking 10 from 5 with a floor of 0 answered " + r.status(), null))
                        : timed("stale write", steps, () -> Storage.put(ns, key, value, 1)))
                .thenCompose(r -> r.status() != StorageResult.Status.CONFLICT ? stop(new StorageResult(StorageResult.Status.FAILED, r.record(), "a write naming version 1 of a record at version " + r.record().version() + " answered " + r.status(), null))
                        : timed("delete", steps, () -> Storage.delete(ns, key, Storage.ANY_VERSION)))
                .thenCompose(r -> !r.ok() ? stop(r) : timed("read after delete", steps, () -> Storage.get(ns, key)))
                .whenComplete((r, e) -> {
                    StringJoiner times = new StringJoiner(", ");
                    synchronized (steps) {
                        for (Step s : steps) times.add(s.name() + " " + String.format(java.util.Locale.ROOT, "%.1f", s.micros() / 1000.0) + " ms");
                    }
                    long ms = (System.nanoTime() - total) / 1_000_000;
                    Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null ? e.getCause() : e;
                    StorageResult why = cause instanceof StopTest stop ? stop.result : r;
                    if (cause == null && r != null && r.ok() && !r.record().exists()) {
                        say(source, "Storage test passed in " + ms + " ms on " + where + ": " + times + ".", false);
                        return;
                    }
                    Step last = steps.isEmpty() ? null : steps.get(steps.size() - 1);
                    String reason = why != null ? why.status() + (why.message().isEmpty() ? "" : " " + why.message())
                            : cause != null ? cause.toString() : "the record was still there after its delete";
                    say(source, "Storage test FAILED at " + (last == null ? "the start" : last.name()) + ": " + reason + " (" + times + ") on " + where, true);
                    Storage.delete(ns, key, Storage.ANY_VERSION);
                });
        return 1;
    }

    private static CompletableFuture<StorageResult> timed(String name, List<Step> steps, java.util.function.Supplier<CompletableFuture<StorageResult>> call) {
        long start = System.nanoTime();
        return call.get().thenApply(r -> {
            synchronized (steps) {
                steps.add(new Step(name, (System.nanoTime() - start) / 1000, r));
            }
            return r;
        });
    }

    /** Ends the chain early with this result (later steps pass it on). */
    private static CompletableFuture<StorageResult> stop(StorageResult r) {
        CompletableFuture<StorageResult> f = new CompletableFuture<>();
        f.completeExceptionally(new StopTest(r));
        return f;
    }

    private static final class StopTest extends RuntimeException {
        final transient StorageResult result;

        StopTest(StorageResult result) {
            super(result.status() + (result.message().isEmpty() ? "" : " " + result.message()), null, false, false);
            this.result = result;
        }
    }

    // ------------------------------------------------------------------ migrate

    private static int migrate(CommandSourceStack source, String what) {
        StorageMigration.Options o;
        try {
            o = StorageMigration.parse(what);
        } catch (IllegalArgumentException e) {
            return fail(source, "Migrate: " + e.getMessage());
        }
        say(source, "Migration started" + (o.dryRun() ? " (dry run)" : "") + "; the report follows when it is done.", false);
        StorageMigration.start(o, line -> {
            StorageMigration.log(line);
            say(source, line, false);
        }).whenComplete((report, e) -> {
            if (e != null) {
                Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null ? e.getCause() : e;
                StorageMigration.log("failed: " + cause.getMessage());
                say(source, "Migration failed: " + cause.getMessage(), true);
                return;
            }
            String line = (o.dryRun() ? "Dry run done: would be " : "Migration done: ") + report.line() + ".";
            StorageMigration.log(line);
            say(source, line, report.failed() > 0);
            for (String p : report.problems()) say(source, "  " + p, true);
        });
        return 1;
    }
}
