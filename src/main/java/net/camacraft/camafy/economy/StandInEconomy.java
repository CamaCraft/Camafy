package net.camacraft.camafy.economy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.servers.ServerNetwork;
import net.camacraft.camafy.storage.Storage;
import net.camacraft.camafy.storage.StorageKeys;
import net.camacraft.camafy.storage.StorageMode;
import net.camacraft.camafy.storage.StorageResult;
import net.camacraft.camafy.storage.StoredRecord;
import net.camacraft.camafy.util.io.JsonStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongUnaryOperator;
import java.util.stream.Stream;

/**
 * Camafy's stand-in economy (0.1.96): what {@link Economy} uses while no economy mod has registered
 * ({@code [economy] standIn}). It keeps one file per player, {@code <uuid>.json}, in {@code [economy] directory}
 * (default {@code camafy/economy} in the world's folder):
 * <pre>{@code {"uuid": "…", "name": "Steve", "balance": 1250, "updated": 1763030000000, "reason": "gamestart:match_reward"}}</pre>
 * Every change reads the file fresh, writes it whole to a temporary file and moves that into place in one step, and
 * holds the folder's lock file ({@code .lock}, an operating-system lock) while it reads and writes: servers on one
 * machine that share the folder share the balances and never lose each other's changes. Each change is also a line in
 * {@code ledger-<yyyy-MM>.log} beside them (time, player, change, new balance, mod, key, detail). A file that can't be
 * read is never overwritten: that player's changes fail until staff mend it. The work runs on a thread of its own.
 *
 * <p><b>On the shared storage (0.1.98, {@code [economy] onSharedStorage}):</b> the balances are records of Camafy's
 * storage layer instead ({@link net.camacraft.camafy.storage.Storage}, namespace {@value #NAMESPACE}, key the player's
 * UUID, value {@code {"uuid", "name", "balance", "reason"}}). A deposit or withdrawal is one {@code add} on the store,
 * never below zero, and a transfer one {@code transfer}: in a network (the storage's {@code network} mode) both run on the
 * hub in one step, so two servers can never spend the same coins. The ledger stays a file of the server that made the
 * change, in the folder above. The first time a server starts with this on, the 0.1.96 files in the folder are read once
 * into the storage (a balance the storage already has is kept, and the file's is written to {@code migration.log}) and
 * the folder is renamed {@code <name>.migrated}, its files as they were. Off: the files as in 0.1.96.
 *
 * <p><b>For an economy mod taking over:</b> {@link #balances()} reads every balance (a map of player to balance) and
 * {@link #imported()} / {@link #markImported(String)} keep a note so the import happens once (on the shared storage:
 * the record {@code imported} of {@value #META}; else {@code imported.json} in the folder). See
 * {@code docs/ECONOMY.md}, "Write an economy mod".
 *
 * @since 0.1.96
 */
public final class StandInEconomy implements EconomyProvider {

    public static final StandInEconomy INSTANCE = new StandInEconomy();

    /** The balances' namespace on the shared storage (0.1.98). */
    public static final String NAMESPACE = "camafy.economy";
    /** The stand-in's notes on the shared storage (the import note) (0.1.98). */
    public static final String META = "camafy.economy.meta";
    private static final long LAYER_WAIT_S = 30;
    private static volatile boolean migrationDone;
    private static volatile boolean migrating;

    /** Players' names as the server last saw them at a login, for the files (a person reading them needs a name). */
    static final Map<UUID, String> NAMES = new ConcurrentHashMap<>();

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Camafy economy stand-in");
        t.setDaemon(true);
        return t;
    });
    private static final String LOCK = ".lock";
    private static final String IMPORTED = "imported.json";
    /** The note a server leaves in the 0.1.96 folder once its balances are on the shared storage (0.1.98). */
    private static final String MIGRATED = "migrated.json";
    private static final long LOCK_WAIT_MS = 10_000;
    private static boolean badDirWarned;

    private StandInEconomy() {}

    @Override
    public String id() {
        return "camafy:stand-in";
    }

    @Override
    public String currencySingular() {
        return EconomyConfig.currencySingular();
    }

    @Override
    public String currencyPlural() {
        return EconomyConfig.currencyPlural();
    }

    // ------------------------------------------------------------------ where

    /**
     * The stand-in's folder: {@code [economy] directory} (absolute, or relative to the game folder), else
     * {@code camafy/economy} in the running server's world. Null with no server running and no directory set.
     */
    @Nullable
    public static Path directory() {
        String configured = EconomyConfig.directory();
        if (!configured.isEmpty()) {
            try {
                Path p = Path.of(configured);
                return p.isAbsolute() ? p : FMLPaths.GAMEDIR.get().resolve(p).normalize();
            } catch (InvalidPathException e) {
                if (!badDirWarned) {
                    badDirWarned = true;
                    Camafy.LOGGER.warn("[Camafy] [economy] directory '{}' isn't a path; the world's folder is used", configured);
                }
            }
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getWorldPath(LevelResource.ROOT).resolve("camafy").resolve("economy");
    }

    private static Path file(Path dir, UUID player) {
        return dir.resolve(player + ".json");
    }

    // ------------------------------------------------------------------ the provider

    /** Whether the balances are on the shared storage (0.1.98): {@code [economy] onSharedStorage} and the storage's own switch. */
    public static boolean onStorage() {
        return EconomyConfig.onSharedStorage() && Storage.enabled();
    }

    @Override
    public CompletableFuture<EconomyResult> balance(UUID player) {
        if (onStorage()) {
            return Storage.get(NAMESPACE, player.toString()).thenApply(r -> r.ok() ? EconomyResult.ok(balanceOf(r.record())) : failed(r));
        }
        Path dir = directory();
        if (dir == null) return CompletableFuture.completedFuture(EconomyResult.failed("no server is running"));
        return CompletableFuture.supplyAsync(() -> {
            try {
                return EconomyResult.ok(read(file(dir, player)));
            } catch (IOException | RuntimeException e) {
                return EconomyResult.failed(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, IO);
    }

    @Override
    public CompletableFuture<EconomyResult> deposit(UUID player, long amount, EconomyReason reason) {
        if (onStorage()) return layerAdd(player, amount, reason);
        return change(player, reason, amount, b -> Math.addExact(b, amount));
    }

    @Override
    public CompletableFuture<EconomyResult> withdraw(UUID player, long amount, EconomyReason reason) {
        if (onStorage()) return layerAdd(player, -amount, reason);
        return change(player, reason, -amount, b -> b >= amount ? b - amount : -1);
    }

    @Override
    public CompletableFuture<EconomyResult> set(UUID player, long amount, EconomyReason reason) {
        if (onStorage()) return layerSet(player, amount, reason);
        return change(player, reason, Long.MIN_VALUE, b -> amount);
    }

    // ------------------------------------------------------------------ on the shared storage (0.1.98)

    /** A balance from its record: 0 when there is none. */
    private static long balanceOf(StoredRecord r) {
        return Math.max(0, r.getLong("balance", 0));
    }

    private static EconomyResult failed(StorageResult r) {
        if (r.status() == StorageResult.Status.TIMED_OUT) {
            return EconomyResult.failed("the shared storage didn't answer in time: the change may or may not have happened; read the balance again");
        }
        return EconomyResult.failed("the shared storage answered " + r.status() + (r.message().isEmpty() ? "" : ": " + r.message()));
    }

    /** The fields set beside the balance in every change: who (for a person reading the store) and why. */
    private static JsonObject also(UUID player, EconomyReason reason) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", player.toString());
        String name = NAMES.get(player);
        if (name != null && !name.isEmpty()) o.addProperty("name", name);
        o.addProperty("reason", reason.key());
        return o;
    }

    private CompletableFuture<EconomyResult> layerAdd(UUID player, long delta, EconomyReason reason) {
        return Storage.add(NAMESPACE, player.toString(), "balance", delta, 0, also(player, reason)).thenApply(r -> switch (r.status()) {
            case OK -> {
                long after = balanceOf(r.record());
                ledgerLater(player, (delta >= 0 ? "+" : "") + delta, after, reason);
                yield EconomyResult.ok(after);
            }
            case BELOW_FLOOR -> EconomyResult.insufficient(balanceOf(r.record()));
            case REFUSED -> r.message().contains("too large") ? EconomyResult.invalid("the balance would be too large") : failed(r);
            default -> failed(r);
        });
    }

    private CompletableFuture<EconomyResult> layerSet(UUID player, long amount, EconomyReason reason) {
        JsonObject fields = also(player, reason);
        return Storage.update(NAMESPACE, player.toString(), v -> {
            JsonObject next = v == null ? new JsonObject() : v;
            fields.entrySet().forEach(e -> next.add(e.getKey(), e.getValue().deepCopy()));
            next.addProperty("balance", amount);
            return next;
        }).thenApply(r -> {
            if (!r.ok()) return failed(r);
            ledgerLater(player, "=" + amount, amount, reason);
            return EconomyResult.ok(balanceOf(r.record()));
        });
    }

    private CompletableFuture<EconomyResult> layerTransfer(UUID from, UUID to, long amount, EconomyReason reason) {
        return Storage.transfer(NAMESPACE, from.toString(), to.toString(), "balance", amount, 0, also(from, reason), also(to, reason)).thenApply(r -> switch (r.status()) {
            case OK -> {
                long payer = balanceOf(r.record());
                ledgerLater(from, "-" + amount + " to " + to, payer, reason);
                if (r.other() != null) ledgerLater(to, "+" + amount + " from " + from, balanceOf(r.other()), reason);
                yield EconomyResult.ok(payer);
            }
            case BELOW_FLOOR -> EconomyResult.insufficient(balanceOf(r.record()));
            case REFUSED -> r.message().contains("too large") ? EconomyResult.invalid("the payee's balance would be too large") : failed(r);
            default -> failed(r);
        });
    }

    /** A ledger line in this server's stand-in folder, off the caller's thread. */
    private static void ledgerLater(UUID player, String change, long balance, EconomyReason reason) {
        Path dir = directory();
        if (dir == null) return;
        String name = NAMES.getOrDefault(player, "");
        try {
            IO.execute(() -> {
                try {
                    Files.createDirectories(dir);
                } catch (IOException e) {
                    return;
                }
                ledger(dir, player, name, change, balance, reason);
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // shutting down
        }
    }

    /**
     * One change of one balance under the folder's lock: read fresh, worked out ({@code next} answers -1 for a
     * refusal), written, logged. {@code delta} is what the ledger shows (Long.MIN_VALUE: a set).
     */
    private CompletableFuture<EconomyResult> change(UUID player, EconomyReason reason, long delta, LongUnaryOperator next) {
        Path dir = directory();
        if (dir == null) return CompletableFuture.completedFuture(EconomyResult.failed("no server is running"));
        String name = NAMES.getOrDefault(player, "");
        return CompletableFuture.supplyAsync(() -> {
            try {
                return locked(dir, () -> {
                    Path f = file(dir, player);
                    long before = read(f);
                    long after;
                    try {
                        after = next.applyAsLong(before);
                    } catch (ArithmeticException e) {
                        return EconomyResult.invalid("the balance would be too large");
                    }
                    if (after < 0) return EconomyResult.insufficient(before);
                    write(dir, player, name, after, reason);
                    ledger(dir, player, name, delta == Long.MIN_VALUE ? "=" + after : (delta >= 0 ? "+" : "") + delta, after, reason);
                    return EconomyResult.ok(after);
                });
            } catch (IOException | RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] The stand-in economy could not change the balance of {} ({}): {}", player, reason, e.toString());
                return EconomyResult.failed(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, IO);
    }

    @Override
    public CompletableFuture<EconomyResult> transfer(UUID from, UUID to, long amount, EconomyReason reason) {
        if (onStorage()) return layerTransfer(from, to, amount, reason);
        Path dir = directory();
        if (dir == null) return CompletableFuture.completedFuture(EconomyResult.failed("no server is running"));
        String fromName = NAMES.getOrDefault(from, ""), toName = NAMES.getOrDefault(to, "");
        return CompletableFuture.supplyAsync(() -> {
            try {
                return locked(dir, () -> {
                    long a = read(file(dir, from)), b = read(file(dir, to));
                    if (a < amount) return EconomyResult.insufficient(a);
                    long b2;
                    try {
                        b2 = Math.addExact(b, amount);
                    } catch (ArithmeticException e) {
                        return EconomyResult.invalid("the payee's balance would be too large");
                    }
                    write(dir, from, fromName, a - amount, reason);
                    try {
                        write(dir, to, toName, b2, reason);
                    } catch (IOException e) {
                        write(dir, from, fromName, a, reason);   // both or neither
                        throw e;
                    }
                    ledger(dir, from, fromName, "-" + amount + " to " + to, a - amount, reason);
                    ledger(dir, to, toName, "+" + amount + " from " + from, b2, reason);
                    return EconomyResult.ok(a - amount);
                });
            } catch (IOException | RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] The stand-in economy could not move money from {} to {} ({}): {}", from, to, reason, e.toString());
                return EconomyResult.failed(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, IO);
    }

    // ------------------------------------------------------------------ files

    private interface Work<T> {
        T run() throws IOException;
    }

    /** Runs {@code work} holding the folder's lock file (another server's change waits, and so does this one). */
    private static <T> T locked(Path dir, Work<T> work) throws IOException {
        Files.createDirectories(dir);
        try (FileChannel channel = FileChannel.open(dir.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock lock = null;
            long until = System.currentTimeMillis() + LOCK_WAIT_MS;
            while (lock == null) {
                try {
                    lock = channel.tryLock();
                } catch (OverlappingFileLockException e) {
                    lock = null;   // held in this process (cannot happen with one worker); wait as for another server
                }
                if (lock != null) break;
                if (System.currentTimeMillis() > until) throw new IOException("the economy folder stayed locked by another server for " + LOCK_WAIT_MS / 1000 + " s");
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted while waiting for the economy folder's lock");
                }
            }
            try {
                return work.run();
            } finally {
                lock.release();
            }
        }
    }

    /** A balance from its file: 0 when there is none. A file that can't be read is an error, never a zero. */
    private static long read(Path file) throws IOException {
        if (!Files.exists(file)) return 0;
        String text = null;
        for (int attempt = 0; text == null; attempt++) {
            try {
                text = Files.readString(file, StandardCharsets.UTF_8);
            } catch (FileSystemException e) {
                // Windows: a file being moved into place by another server is not readable for a moment
                if (attempt >= 20) throw e;
                pause();
            }
        }
        try {
            JsonElement tree = JsonParser.parseString(text);
            JsonElement b = tree.isJsonObject() ? tree.getAsJsonObject().get("balance") : null;
            if (b == null || !b.isJsonPrimitive()) throw new IOException("it has no balance");
            long balance = b.getAsLong();
            if (balance < 0) throw new IOException("its balance is below zero");
            return balance;
        } catch (RuntimeException e) {
            throw new IOException("the balance file " + file.getFileName() + " can't be read (" + e.getMessage() + "); mend it by hand", e);
        }
    }

    private static void write(Path dir, UUID player, String name, long balance, EconomyReason reason) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", player.toString());
        if (name.isEmpty()) {
            // keep the name the file already had
            try {
                JsonElement old = JsonParser.parseString(Files.readString(file(dir, player), StandardCharsets.UTF_8));
                if (old.isJsonObject() && old.getAsJsonObject().has("name")) name = old.getAsJsonObject().get("name").getAsString();
            } catch (IOException | RuntimeException ignored) {
                // no file yet, or no name in it
            }
        }
        o.addProperty("name", name);
        o.addProperty("balance", balance);
        o.addProperty("updated", System.currentTimeMillis());
        o.addProperty("reason", reason.key());
        Path target = file(dir, player);
        Path temp = dir.resolve(player + ".json." + Long.toHexString(ThreadLocalRandom.current().nextLong()) + ".tmp");
        Files.writeString(temp, JsonStore.GSON.toJson(o), StandardCharsets.UTF_8);
        try {
            for (int attempt = 0; ; attempt++) {
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    return;
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);   // a share without atomic moves
                    return;
                } catch (FileSystemException e) {
                    // Windows: another server is reading the file this moment
                    if (attempt >= 40) throw e;
                    pause();
                }
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void ledger(Path dir, UUID player, String name, String change, long balance, EconomyReason reason) {
        String now = Instant.now().toString();
        String month = DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneOffset.UTC).format(Instant.now());
        String line = now + " " + player + " " + (name.isEmpty() ? "?" : name) + " " + change + " = " + balance + " "
                + reason.mod() + " " + reason.key() + (reason.detail().isEmpty() ? "" : " \"" + reason.detail().replace("\"", "'") + "\"") + System.lineSeparator();
        try {
            Files.writeString(dir.resolve("ledger-" + month + ".log"), line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] The stand-in economy's ledger could not be written: {}", e.toString());
        }
    }

    private static void pause() throws IOException {
        try {
            Thread.sleep(25);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    // ------------------------------------------------------------------ for an economy mod taking over

    /**
     * Every balance the stand-in keeps, read now: player to balance (on the shared storage, every record of
     * {@value #NAMESPACE}; else the files in {@link #directory()}). Records or files that can't be read are left out,
     * with a line in the log each. Waits for the store: call it off the server thread or once at start.
     */
    public static Map<UUID, Long> balances() throws IOException {
        if (onStorage()) return layerBalances();
        Path dir = directory();
        return dir == null ? Map.of() : balances(dir);
    }

    private static Map<UUID, Long> layerBalances() throws IOException {
        try {
            StorageKeys keys = Storage.list(NAMESPACE).get(LAYER_WAIT_S, TimeUnit.SECONDS);
            if (!keys.ok()) throw new IOException("the shared storage can't list the balances: " + keys.status() + " " + keys.message());
            Map<UUID, Long> out = new LinkedHashMap<>();
            for (String key : keys.keys()) {
                UUID id;
                try {
                    id = UUID.fromString(key);
                } catch (IllegalArgumentException e) {
                    continue;
                }
                StorageResult r = Storage.get(NAMESPACE, key).get(LAYER_WAIT_S, TimeUnit.SECONDS);
                if (r.exists()) out.put(id, balanceOf(r.record()));
                else if (!r.ok()) Camafy.LOGGER.warn("[Camafy] Left out of the stand-in's balances: {} ({} {})", key, r.status(), r.message());
            }
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while reading the balances");
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("the shared storage didn't answer: " + e, e);
        }
    }

    /** Every balance in a folder of the stand-in's files. */
    public static Map<UUID, Long> balances(Path dir) throws IOException {
        Map<UUID, Long> out = new LinkedHashMap<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                String fileName = f.getFileName().toString();
                if (!fileName.endsWith(".json") || fileName.equals(IMPORTED)) continue;
                UUID id;
                try {
                    id = UUID.fromString(fileName.substring(0, fileName.length() - 5));
                } catch (IllegalArgumentException e) {
                    continue;
                }
                try {
                    out.put(id, read(f));
                } catch (IOException e) {
                    Camafy.LOGGER.warn("[Camafy] Left out of the stand-in's balances: {}", e.getMessage());
                }
            }
        }
        return out;
    }

    /**
     * Whether an economy mod noted that it imported the stand-in's balances ({@link #markImported}). On the shared
     * storage this waits for the store (up to 30 s): call it off the server thread or once at start.
     */
    public static boolean imported() {
        if (onStorage()) {
            try {
                return Storage.get(META, "imported").get(LAYER_WAIT_S, TimeUnit.SECONDS).exists();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (ExecutionException | TimeoutException e) {
                return false;
            }
        }
        Path dir = directory();
        return dir != null && Files.exists(dir.resolve(IMPORTED));
    }

    /** Notes that {@code by} (an economy mod's id) imported the stand-in's balances, so it does not do it twice. */
    public static boolean markImported(String by) {
        JsonObject o = new JsonObject();
        o.addProperty("by", by == null ? "" : by);
        o.addProperty("at", System.currentTimeMillis());
        if (onStorage()) {
            try {
                return Storage.put(META, "imported", o, Storage.ANY_VERSION).get(LAYER_WAIT_S, TimeUnit.SECONDS).ok();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (ExecutionException | TimeoutException e) {
                return false;
            }
        }
        Path dir = directory();
        if (dir == null) return false;
        return JsonStore.standard().write(dir.resolve(IMPORTED), o);
    }

    // ------------------------------------------------------------------ the 0.1.96 files onto the shared storage (0.1.98)

    /**
     * Once a server runs with the balances on the shared storage, the 0.1.96 files in {@link #directory()} are read into
     * it once: a player the storage has no balance for gets the file's; one it has keeps the storage's (the file's goes
     * to {@code migration.log} for staff). The folder is then renamed {@code <name>.migrated}, its files as they were.
     * Servers that share the folder take its lock in turn, and a note ({@code migrated.json}) tells a later one it is
     * done. In the network mode it waits for the hub. Called now and then from {@link Economy}'s tick until done.
     */
    static void migrateOldFiles() {
        if (migrationDone || migrating || !onStorage() || !EconomyConfig.standIn()) return;
        Path dir = directory();
        if (dir == null) return;
        if (!hasOldBalances(dir)) {
            migrationDone = true;
            return;
        }
        if (Storage.mode() == StorageMode.NETWORK && !ServerNetwork.connected()) return;   // the hub keeps them: wait for it
        migrating = true;
        try {
            IO.execute(() -> {
                try {
                    migrationDone = migrateNow(dir);
                } finally {
                    migrating = false;
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            migrating = false;
        }
    }

    /** For the gametests: the migration of {@code dir}, now, on the caller's thread. */
    public static boolean migrateNow(Path dir) {
        if (!Files.isDirectory(dir)) return true;
        int moved = 0, kept = 0, broken = 0;
        List<String> lines = new ArrayList<>();
        try {
            boolean ran = locked(dir, () -> {
                if (Files.exists(dir.resolve(MIGRATED))) return false;   // another server did it; only the rename is left
                return true;
            });
            if (ran) {
                Map<UUID, JsonObject> files = new LinkedHashMap<>();
                try (Stream<Path> list = Files.list(dir)) {
                    for (Path f : list.toList()) {
                        String fileName = f.getFileName().toString();
                        if (!fileName.endsWith(".json")) continue;
                        UUID id;
                        try {
                            id = UUID.fromString(fileName.substring(0, fileName.length() - 5));
                        } catch (IllegalArgumentException e) {
                            continue;
                        }
                        try {
                            long balance = read(f);
                            JsonObject v = new JsonObject();
                            v.addProperty("uuid", id.toString());
                            String name = "";
                            try {
                                JsonElement tree = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
                                if (tree.isJsonObject() && tree.getAsJsonObject().has("name")) name = tree.getAsJsonObject().get("name").getAsString();
                            } catch (RuntimeException ignored) {
                                // the balance was read; a name is a nicety
                            }
                            if (!name.isEmpty()) v.addProperty("name", name);
                            v.addProperty("balance", balance);
                            v.addProperty("reason", "camafy:migrated");
                            files.put(id, v);
                        } catch (IOException e) {
                            broken++;
                            lines.add("not moved, can't be read: " + fileName + " (" + e.getMessage() + ")");
                        }
                    }
                }
                for (Map.Entry<UUID, JsonObject> e : files.entrySet()) {
                    String key = e.getKey().toString();
                    StorageResult now = Storage.get(NAMESPACE, key).get(LAYER_WAIT_S, TimeUnit.SECONDS);
                    if (!now.ok()) {
                        Camafy.LOGGER.warn("[Camafy] The stand-in's 0.1.96 balances wait for the shared storage ({} {}); trying again later", now.status(), now.message());
                        return false;
                    }
                    long file = e.getValue().get("balance").getAsLong();
                    if (now.record().exists()) {
                        kept++;
                        lines.add("kept the storage's balance of " + key + ": " + balanceOf(now.record()) + " (the file said " + file + ")");
                        continue;
                    }
                    StorageResult put = Storage.put(NAMESPACE, key, e.getValue(), 0).get(LAYER_WAIT_S, TimeUnit.SECONDS);
                    if (put.ok()) {
                        moved++;
                    } else if (put.status() == StorageResult.Status.CONFLICT) {
                        kept++;
                        lines.add("kept the storage's balance of " + key + ": " + balanceOf(put.record()) + " (the file said " + file + ", written meanwhile)");
                    } else {
                        Camafy.LOGGER.warn("[Camafy] The stand-in's 0.1.96 balances wait for the shared storage ({} {}); trying again later", put.status(), put.message());
                        return false;
                    }
                }
                int m = moved, k = kept, b = broken;
                locked(dir, () -> {
                    JsonObject note = new JsonObject();
                    note.addProperty("at", System.currentTimeMillis());
                    note.addProperty("by", ServerNetwork.thisServer());
                    note.addProperty("moved", m);
                    note.addProperty("kept", k);
                    note.addProperty("unreadable", b);
                    JsonStore.standard().write(dir.resolve(MIGRATED), note);
                    StringBuilder log = new StringBuilder();
                    for (String line : lines) log.append(Instant.now()).append(' ').append(line).append(System.lineSeparator());
                    if (log.length() > 0) Files.writeString(dir.resolve("migration.log"), log.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    return true;
                });
            }
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] The stand-in's 0.1.96 balances could not be moved to the shared storage yet: {}", e.toString());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException e) {
            Camafy.LOGGER.warn("[Camafy] The stand-in's 0.1.96 balances wait for the shared storage: {}", e.toString());
            return false;
        }
        Path renamed = dir.resolveSibling(dir.getFileName() + ".migrated");
        if (Files.exists(renamed)) renamed = dir.resolveSibling(dir.getFileName() + ".migrated-" + System.currentTimeMillis());
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(dir, renamed);
                break;
            } catch (NoSuchFileException e) {
                break;   // another server sharing the folder renamed it first
            } catch (IOException e) {
                if (attempt >= 20) {
                    Camafy.LOGGER.warn("[Camafy] The stand-in's 0.1.96 folder {} was moved to the shared storage but can't be renamed: {}; rename it by hand", dir, e.toString());
                    return true;
                }
                try {
                    Thread.sleep(250);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return true;
                }
            }
        }
        Camafy.LOGGER.info("[Camafy] The stand-in's 0.1.96 balances are on the shared storage now: {} moved, {} kept the storage's, {} unreadable; the old folder is {}",
                moved, kept, broken, renamed);
        return true;
    }

    /** Whether the folder holds 0.1.96 balance files ({@code <uuid>.json}). */
    private static boolean hasOldBalances(Path dir) {
        if (!Files.isDirectory(dir)) return false;
        try (Stream<Path> files = Files.list(dir)) {
            return files.anyMatch(f -> {
                String n = f.getFileName().toString();
                if (!n.endsWith(".json") || n.length() != 41) return false;
                try {
                    UUID.fromString(n.substring(0, 36));
                    return true;
                } catch (IllegalArgumentException e) {
                    return false;
                }
            });
        } catch (IOException e) {
            return false;
        }
    }
}
