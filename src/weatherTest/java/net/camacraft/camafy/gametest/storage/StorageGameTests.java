package net.camacraft.camafy.gametest.storage;

import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.economy.StandInEconomy;
import net.camacraft.camafy.storage.DatabaseBackend;
import net.camacraft.camafy.storage.LocalBackend;
import net.camacraft.camafy.storage.Storage;
import net.camacraft.camafy.storage.StorageBackend;
import net.camacraft.camafy.storage.StorageChange;
import net.camacraft.camafy.storage.StorageKeys;
import net.camacraft.camafy.storage.StorageMode;
import net.camacraft.camafy.storage.StorageResult;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Camafy 0.1.98's shared storage: the API through {@link Storage} on the gametest server (which is in no network, so its
 * mode is local: the world's folder), and each backend's contract on its own: compare-and-set, update retried on a
 * conflict, add above a floor, transfer both or neither, paged lists, two writers on one folder (two servers on one
 * machine) never losing a change or spending past the floor, a broken file never overwritten, a change waiting for
 * another server's lock. The database tests run against the database named by the environment variable
 * {@code CAMAFY_STORAGE_TEST_DATABASE} (a jdbc url; {@code CAMAFY_STORAGE_TEST_USER} and
 * {@code CAMAFY_STORAGE_TEST_PASSWORD}); without it they pass with a line in the log that they were skipped.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class StorageGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String NS = "camafy.gametest";

    static {
        Storage.namespace(NS);
    }

    private static StorageResult get(CompletableFuture<StorageResult> f) {
        try {
            return f.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            return StorageResult.of(StorageResult.Status.FAILED, "?", "?", "no answer: " + e);
        }
    }

    private static StorageKeys keys(CompletableFuture<StorageKeys> f) {
        try {
            return f.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            return StorageKeys.failed(StorageResult.Status.FAILED, "no answer: " + e);
        }
    }

    private static JsonObject value(String field, Object v) {
        JsonObject o = new JsonObject();
        if (v instanceof Number n) o.addProperty(field, n);
        else o.addProperty(field, String.valueOf(v));
        return o;
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** A folder of the test world for backends of their own (two "servers" sharing it). */
    private static Path sharedFolder(String name) {
        return Storage.localFolder().getParent().resolve("gametest-" + name + "-" + Long.toHexString(System.nanoTime()));
    }

    // ------------------------------------------------------------------ the API on the local mode

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void theGametestServerKeepsRecordsInItsWorld(GameTestHelper h) {
        if (Storage.mode() != StorageMode.LOCAL) h.fail("a server in no network should be local, not " + Storage.mode());
        if (!Storage.describe().contains("storage")) h.fail("the store should be the world's storage folder: " + Storage.describe());
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void aRecordIsWrittenReadComparedAndDeleted(GameTestHelper h) {
        String k = key();
        StorageResult r = get(Storage.put(NS, k, value("a", 1), 0));
        if (!r.ok() || r.record().version() != 1) h.fail("a new record should be version 1: " + r);
        r = get(Storage.get(NS, k));
        if (!r.exists() || r.record().getLong("a", -1) != 1) h.fail("the record read should be the one written: " + r);
        r = get(Storage.put(NS, k, value("a", 2), 0));
        if (r.status() != StorageResult.Status.CONFLICT || r.record().getLong("a", -1) != 1) h.fail("a put for a new record over one that exists should conflict with it: " + r);
        r = get(Storage.put(NS, k, value("a", 2), 1));
        if (!r.ok() || r.record().version() != 2) h.fail("a put naming version 1 should make version 2: " + r);
        r = get(Storage.put(NS, k, value("a", 3), 1));
        if (r.status() != StorageResult.Status.CONFLICT || r.record().version() != 2) h.fail("a second put naming version 1 should conflict with version 2: " + r);
        r = get(Storage.delete(NS, k, 1));
        if (r.status() != StorageResult.Status.CONFLICT) h.fail("a delete naming a stale version should conflict: " + r);
        r = get(Storage.delete(NS, k, 2));
        if (!r.ok()) h.fail("a delete naming the version should go: " + r);
        r = get(Storage.get(NS, k));
        if (!r.ok() || r.record().exists()) h.fail("the record should be gone: " + r);
        if (!Storage.cached(NS, k).map(c -> !c.exists()).orElse(false)) h.fail("the cache should know the record is gone");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void namesValuesAndNamespacesAreChecked(GameTestHelper h) {
        if (get(Storage.get("camafy.not.registered", "x")).status() != StorageResult.Status.REFUSED) h.fail("an unregistered namespace should be refused");
        if (get(Storage.get(NS, "../evil")).status() != StorageResult.Status.REFUSED) h.fail("a key with a path should be refused");
        if (get(Storage.get(NS, "con")).status() != StorageResult.Status.REFUSED) h.fail("a device name should be refused");
        if (get(Storage.get(NS, "")).status() != StorageResult.Status.REFUSED) h.fail("an empty key should be refused");
        JsonObject big = new JsonObject();
        big.addProperty("s", "x".repeat(300 * 1024));
        if (get(Storage.put(NS, key(), big, Storage.ANY_VERSION)).status() != StorageResult.Status.REFUSED) h.fail("a record above 256 KB should be refused");
        try {
            Storage.namespace("Not A Namespace!");
            h.fail("a bad namespace should not register");
        } catch (IllegalArgumentException expected) {
            // refused
        }
        String k = key();
        StorageResult r = get(Storage.put(NS, k.toUpperCase(java.util.Locale.ROOT), value("a", 1), 0));
        if (!r.ok() || !r.record().key().equals(k)) h.fail("keys should be lower-cased: " + r);
        get(Storage.delete(NS, k, Storage.ANY_VERSION));
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void addNeverGoesBelowItsFloor(GameTestHelper h) {
        String k = key();
        StorageResult r = get(Storage.add(NS, k, "coins", 100, 0));
        if (!r.ok() || r.record().getLong("coins", -1) != 100) h.fail("100 added to nothing should be 100: " + r);
        r = get(Storage.add(NS, k, "coins", -30, 0));
        if (!r.ok() || r.record().getLong("coins", -1) != 70) h.fail("30 taken from 100 should leave 70: " + r);
        r = get(Storage.add(NS, k, "coins", -100, 0));
        if (r.status() != StorageResult.Status.BELOW_FLOOR || r.record().getLong("coins", -1) != 70) h.fail("100 taken from 70 with a floor of 0 should be refused with 70: " + r);
        r = get(Storage.add(NS, k, "coins", -100, Storage.NO_FLOOR));
        if (!r.ok() || r.record().getLong("coins", 0) != -30) h.fail("without a floor it should go to -30: " + r);
        r = get(Storage.add(NS, k, "coins", Long.MAX_VALUE, Storage.NO_FLOOR));
        if (!r.ok()) h.fail("MAX added to -30 still fits: " + r);
        r = get(Storage.add(NS, k, "coins", 100, Storage.NO_FLOOR));
        if (r.status() != StorageResult.Status.REFUSED) h.fail("a sum past a long should be refused: " + r);
        get(Storage.put(NS, k, value("coins", "many"), Storage.ANY_VERSION));
        r = get(Storage.add(NS, k, "coins", 1, 0));
        if (r.status() != StorageResult.Status.REFUSED) h.fail("adding to a field that is not a number should be refused: " + r);
        JsonObject also = value("reason", "test");
        r = get(Storage.add(NS, key(), "n", 5, 0, also));
        if (!r.ok() || !r.record().getString("reason", "").equals("test")) h.fail("the fields set with an add should be there: " + r);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void aTransferIsBothOrNeither(GameTestHelper h) {
        String a = key(), b = key();
        get(Storage.add(NS, a, "coins", 50, 0));
        StorageResult r = get(Storage.transfer(NS, a, b, "coins", 80, 0));
        if (r.status() != StorageResult.Status.BELOW_FLOOR) h.fail("80 from 50 should be refused: " + r);
        if (get(Storage.get(NS, b)).record().exists()) h.fail("a refused transfer made the payee's record");
        r = get(Storage.transfer(NS, a, b, "coins", 30, 0));
        if (!r.ok() || r.record().getLong("coins", -1) != 20 || r.other() == null || r.other().getLong("coins", -1) != 30) h.fail("30 from 50 should leave 20 and 30: " + r);
        if (get(Storage.transfer(NS, a, a, "coins", 1, 0)).status() != StorageResult.Status.REFUSED) h.fail("a transfer to the same record should be refused");
        if (get(Storage.transfer(NS, a, b, "coins", 0, 0)).status() != StorageResult.Status.REFUSED) h.fail("a transfer of 0 should be refused");
        h.succeed();
    }

    /** Another server changes the record between update's read and its write: update reads again and wins next time. */
    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void updateTriesAgainWhenAnotherServerCameFirst(GameTestHelper h) {
        String k = key();
        get(Storage.put(NS, k, value("n", 1), 0));
        LocalBackend other = new LocalBackend(Storage.localFolder(), true);   // a second server on the same folder
        AtomicInteger calls = new AtomicInteger();
        StorageResult r;
        try {
            r = get(Storage.update(NS, k, v -> {
                if (calls.incrementAndGet() == 1) {
                    // the other server writes now, after update's read
                    try {
                        JsonObject theirs = v.deepCopy();
                        theirs.addProperty("theirs", true);
                        other.put(NS, k, theirs, Storage.ANY_VERSION, 0, 0).get(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }
                v.addProperty("n", v.get("n").getAsLong() + 1);
                return v;
            }));
        } finally {
            other.close();
        }
        if (!r.ok()) h.fail("the update should succeed on its second try: " + r);
        if (calls.get() != 2) h.fail("the change should run twice (a conflict, then a win), ran " + calls.get());
        if (!r.record().getBoolean("theirs", false) || r.record().getLong("n", -1) != 2) h.fail("the update should keep the other server's change and add its own: " + r);
        r = get(Storage.update(NS, k, v -> null));
        if (!r.ok() || r.record().version() != 3) h.fail("a change answering null should leave the record as it is: " + r);
        h.succeed();
    }

    /** The limit is long: the changes are made on the storage's own thread, and the test server ticks far faster than 20 a second. */
    @GameTest(template = FLOOR, batch = "camafy_storage", timeoutTicks = 6000)
    public static void listenersHearChangesOnTheServerThread(GameTestHelper h) {
        String k = key();
        List<StorageChange> heard = new CopyOnWriteArrayList<>();
        boolean[] onServerThread = {true};
        Storage.listen(NS, c -> {
            if (!c.key().equals(k)) return;
            if (!h.getLevel().getServer().isSameThread()) onServerThread[0] = false;
            heard.add(c);
        });
        Storage.put(NS, k, value("a", 1), 0);
        Storage.add(NS, k, "a", 1, 0);
        h.succeedWhen(() -> {
            if (heard.size() < 2) throw new net.minecraft.gametest.framework.GameTestAssertException("heard " + heard.size() + " of 2 changes");
            if (!onServerThread[0]) throw new net.minecraft.gametest.framework.GameTestAssertException("a listener ran off the server thread");
            if (!heard.get(0).here() || heard.get(1).record().getLong("a", -1) != 2) throw new net.minecraft.gametest.framework.GameTestAssertException("the changes heard are wrong: " + heard);
        });
    }

    /** Each change says which one it is; nobody waits for an answer in between. */
    @GameTest(template = FLOOR, batch = "camafy_storage", timeoutTicks = 6000)
    public static void changesOfOneRecordAreHeardInTheirOrder(GameTestHelper h) {
        List<String> records = new ArrayList<>();
        java.util.Map<String, List<Long>> heard = new java.util.concurrent.ConcurrentHashMap<>();
        for (int i = 0; i < 12; i++) {
            String k = key();
            records.add(k);
            heard.put(k, new CopyOnWriteArrayList<>());
        }
        Storage.listen(NS, c -> {
            List<Long> of = heard.get(c.key());
            if (of != null) of.add(c.record().getLong("n", -1));
        });
        List<Long> made = new ArrayList<>();
        for (long n = 0; n < 40; n++) {
            made.add(n);
            for (String k : records) Storage.put(NS, k, value("n", n), Storage.ANY_VERSION);
        }
        h.succeedWhen(() -> {
            for (String k : records) {
                List<Long> of = heard.get(k);
                if (of.size() < made.size()) throw new net.minecraft.gametest.framework.GameTestAssertException("heard " + of.size() + " of " + made.size() + " changes");
                if (!of.equals(made)) throw new net.minecraft.gametest.framework.GameTestAssertException("the changes were heard in another order: " + of);
            }
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void everyKeyIsListedInPages(GameTestHelper h) {
        String ns = "camafy.gametest.list" + Long.toHexString(System.nanoTime() & 0xffff);
        Storage.namespace(ns);
        List<String> made = new ArrayList<>();
        List<CompletableFuture<StorageResult>> writes = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            String k = String.format("k%03d", i);
            made.add(k);
            writes.add(Storage.put(ns, k, value("i", i), 0));
        }
        for (CompletableFuture<StorageResult> w : writes) if (!get(w).ok()) h.fail("a write for the list failed");
        StorageKeys all = keys(Storage.list(ns));
        if (!all.ok() || !all.keys().equals(made)) h.fail("the list should hold the 25 keys in order: " + all);
        StorageKeys page = keys(Storage.list(ns, "", 10));
        if (!page.ok() || page.keys().size() != 10 || !page.more()) h.fail("a page of 10 should say there are more: " + page);
        page = keys(Storage.list(ns, "k019", 10));
        if (!page.ok() || page.keys().size() != 5 || page.more() || !page.keys().get(0).equals("k020")) h.fail("the last page should hold k020..k024: " + page);
        h.succeed();
    }

    // ------------------------------------------------------------------ the folder backend: two servers on one machine

    @GameTest(template = FLOOR, batch = "camafy_storage", timeoutTicks = 1200)
    public static void twoServersSharingAFolderNeverLoseAChangeOrOverspend(GameTestHelper h) {
        Path folder = sharedFolder("shared");
        LocalBackend a = new LocalBackend(folder, true), b = new LocalBackend(folder, true);
        try {
            contractConcurrency(h, a, b, "shared.money");
        } finally {
            a.close();
            b.close();
        }
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage", timeoutTicks = 600)
    public static void theFolderBackendKeepsTheContract(GameTestHelper h) {
        LocalBackend a = new LocalBackend(sharedFolder("contract"), false);
        try {
            contract(h, a, "contract.local");
            contractOrder(h, a, "order.local");
        } finally {
            a.close();
        }
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void aBrokenFileIsNeverOverwritten(GameTestHelper h) {
        String k = key();
        Path file = Storage.localFolder().resolve(NS).resolve(k + ".json");
        String broken = "{\"namespace\": \"" + NS + "\", \"version\": 4, \"value\": {\"coins\": 1";
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, broken, StandardCharsets.UTF_8);
        } catch (Exception e) {
            h.fail("could not write the file: " + e);
        }
        StorageResult r = get(Storage.add(NS, k, "coins", 5, 0));
        if (r.status() != StorageResult.Status.FAILED) h.fail("an add onto a file that can't be read should fail: " + r);
        if (get(Storage.get(NS, k)).status() != StorageResult.Status.FAILED) h.fail("a read of a file that can't be read should fail, not answer nothing");
        try {
            if (!Files.readString(file, StandardCharsets.UTF_8).equals(broken)) h.fail("the broken file was overwritten");
            Files.deleteIfExists(file);
        } catch (Exception e) {
            h.fail("the broken file is gone: " + e);
        }
        h.succeed();
    }

    // its own batch: it takes the storage's lock itself, as another server would, and a storage test of the same
    // batch writing at that moment holds that lock in this same JVM (OverlappingFileLockException, never between servers)
    @GameTest(template = FLOOR, batch = "camafy_storage_lock")
    public static void aChangeWaitsForAnotherServersLock(GameTestHelper h) {
        String k = key();
        Path lockFile = Storage.localFolder().resolve(NS).resolve(".lock");
        CompletableFuture<StorageResult> f;
        try {
            Files.createDirectories(lockFile.getParent());
            try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                FileLock held = channel.lock();   // what another server's change holds
                f = Storage.add(NS, k, "n", 7, 0);
                Thread.sleep(300);
                if (f.isDone()) h.fail("a change went ahead while the namespace was locked: " + f.getNow(null));
                held.release();
            }
        } catch (Exception e) {
            h.fail("the lock could not be taken: " + e);
            return;
        }
        StorageResult r = get(f);
        if (!r.ok() || r.record().getLong("n", -1) != 7) h.fail("the change should go ahead once the lock is free: " + r);
        h.succeed();
    }

    // ------------------------------------------------------------------ the economy's 0.1.96 files onto the storage

    @GameTest(template = FLOOR, batch = "camafy_storage")
    public static void theOldEconomyFilesMoveOntoTheStorageOnce(GameTestHelper h) {
        if (!StandInEconomy.onStorage()) {
            h.fail("the stand-in should be on the shared storage by default");
            return;
        }
        Path dir = sharedFolder("economy");
        UUID fresh = UUID.randomUUID(), known = UUID.randomUUID();
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(fresh + ".json"), "{\"uuid\": \"" + fresh + "\", \"name\": \"Alex\", \"balance\": 120}", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(known + ".json"), "{\"uuid\": \"" + known + "\", \"balance\": 80}", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("ledger-2026-11.log"), "a ledger line\n", StandardCharsets.UTF_8);
        } catch (Exception e) {
            h.fail("could not write the old files: " + e);
            return;
        }
        get(Storage.add(StandInEconomy.NAMESPACE, known.toString(), "balance", 500, 0));
        if (!StandInEconomy.migrateNow(dir)) h.fail("the migration should finish");
        StorageResult r = get(Storage.get(StandInEconomy.NAMESPACE, fresh.toString()));
        if (r.record().getLong("balance", -1) != 120 || !r.record().getString("name", "").equals("Alex")) h.fail("the file's balance should be on the storage: " + r);
        r = get(Storage.get(StandInEconomy.NAMESPACE, known.toString()));
        if (r.record().getLong("balance", -1) != 500) h.fail("a balance the storage had should be kept: " + r);
        Path renamed = dir.resolveSibling(dir.getFileName() + ".migrated");
        if (Files.exists(dir) || !Files.exists(renamed.resolve(fresh + ".json")) || !Files.exists(renamed.resolve("migrated.json"))) h.fail("the old folder should be renamed .migrated with its files and a note");
        try {
            if (!Files.readString(renamed.resolve("migration.log"), StandardCharsets.UTF_8).contains(known.toString())) h.fail("the kept balance should be in migration.log");
        } catch (Exception e) {
            h.fail("no migration.log: " + e);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ the database

    private static DatabaseBackend database(String prefix) {
        String url = System.getenv("CAMAFY_STORAGE_TEST_DATABASE");
        if (url == null || url.isBlank()) return null;
        return new DatabaseBackend(new DatabaseBackend.Settings(url, System.getenv("CAMAFY_STORAGE_TEST_USER"), System.getenv("CAMAFY_STORAGE_TEST_PASSWORD"), prefix, 3));
    }

    @GameTest(template = FLOOR, batch = "camafy_storage_db", timeoutTicks = 600)
    public static void theDatabaseBackendKeepsTheContract(GameTestHelper h) {
        DatabaseBackend db = database("gametest_");
        if (db == null) {
            Camafy.LOGGER.info("[storage gametest] skipped: no CAMAFY_STORAGE_TEST_DATABASE");
            h.succeed();
            return;
        }
        try {
            contract(h, db, "contract.db" + Long.toHexString(System.nanoTime() & 0xffffff));
            contractOrder(h, db, "order.db" + Long.toHexString(System.nanoTime() & 0xffffff));
        } finally {
            db.close();
        }
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage_db", timeoutTicks = 1200)
    public static void twoServersSharingADatabaseNeverLoseAChangeOrOverspend(GameTestHelper h) {
        DatabaseBackend a = database("gametest_"), b = database("gametest_");
        if (a == null || b == null) {
            Camafy.LOGGER.info("[storage gametest] skipped: no CAMAFY_STORAGE_TEST_DATABASE");
            h.succeed();
            return;
        }
        try {
            contractConcurrency(h, a, b, "shared.db" + Long.toHexString(System.nanoTime() & 0xffffff));
        } finally {
            a.close();
            b.close();
        }
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_storage_db")
    public static void anUnreachableDatabaseAnswersUnavailable(GameTestHelper h) {
        DatabaseBackend db = new DatabaseBackend(new DatabaseBackend.Settings("jdbc:mariadb://127.0.0.1:1/none?connectTimeout=500", "x", "y", "gametest_", 1));
        try {
            StorageResult r = get(db.get("a.b", "c"));
            if (r.status() != StorageResult.Status.UNAVAILABLE) h.fail("a database nobody listens for should be UNAVAILABLE: " + r);
            if (r.message().contains("y@") || r.message().contains("password")) h.fail("the message should not carry the password: " + r.message());
        } finally {
            db.close();
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ what every backend must do

    /** Compare-and-set, delete, add above a floor, transfer, paged lists: the same answers from every backend. */
    static void contract(GameTestHelper h, StorageBackend s, String ns) {
        StorageResult r = get(s.get(ns, "a"));
        if (!r.ok() || r.record().exists()) h.fail(s.kind() + ": nothing should be there yet: " + r);
        r = get(s.put(ns, "a", value("x", 1), 0, 0, 0));
        if (!r.ok() || r.record().version() != 1) h.fail(s.kind() + ": a new record should be version 1: " + r);
        r = get(s.put(ns, "a", value("x", 2), 0, 0, 0));
        if (r.status() != StorageResult.Status.CONFLICT || r.record().version() != 1) h.fail(s.kind() + ": a second new record should conflict: " + r);
        r = get(s.put(ns, "a", value("x", 2), 1, 0, 0));
        if (!r.ok() || r.record().version() != 2) h.fail(s.kind() + ": version 1 to 2: " + r);
        r = get(s.put(ns, "a", value("x", 3), 1, 0, 0));
        if (r.status() != StorageResult.Status.CONFLICT || r.record().getLong("x", -1) != 2) h.fail(s.kind() + ": a stale put should conflict with version 2: " + r);
        r = get(s.put(ns, "a", value("x", 4), Storage.ANY_VERSION, 0, 0));
        if (!r.ok() || r.record().version() != 3) h.fail(s.kind() + ": a put without a version should make version 3: " + r);
        r = get(s.put(ns, "m", value("x", 9), 0, 7, 1_000_000L));
        if (!r.ok() || r.record().version() != 7 || r.record().updated() != 1_000_000L) h.fail(s.kind() + ": a migrated record should keep its version and time: " + r);
        r = get(s.get(ns, "m"));
        if (r.record().version() != 7 || r.record().updated() != 1_000_000L) h.fail(s.kind() + ": the migrated record read back: " + r);
        r = get(s.delete(ns, "a", 2));
        if (r.status() != StorageResult.Status.CONFLICT) h.fail(s.kind() + ": a stale delete should conflict: " + r);
        r = get(s.delete(ns, "a", 3));
        if (!r.ok() || get(s.get(ns, "a")).record().exists()) h.fail(s.kind() + ": the delete should remove it: " + r);
        r = get(s.delete(ns, "nothing", Storage.ANY_VERSION));
        if (!r.ok()) h.fail(s.kind() + ": deleting nothing is fine: " + r);
        r = get(s.add(ns, "w", "coins", 100, 0, value("name", "Steve")));
        if (!r.ok() || r.record().getLong("coins", -1) != 100 || !r.record().getString("name", "").equals("Steve")) h.fail(s.kind() + ": add 100: " + r);
        r = get(s.add(ns, "w", "coins", -150, 0, null));
        if (r.status() != StorageResult.Status.BELOW_FLOOR || r.record().getLong("coins", -1) != 100) h.fail(s.kind() + ": 150 from 100 should be refused: " + r);
        r = get(s.transfer(ns, "w", "v", "coins", 60, 0, null, null));
        if (!r.ok() || r.record().getLong("coins", -1) != 40 || r.other() == null || r.other().getLong("coins", -1) != 60) h.fail(s.kind() + ": transfer 60: " + r);
        r = get(s.transfer(ns, "w", "v", "coins", 41, 0, null, null));
        if (r.status() != StorageResult.Status.BELOW_FLOOR || get(s.get(ns, "v")).record().getLong("coins", -1) != 60) h.fail(s.kind() + ": a refused transfer moved money: " + r);
        List<String> made = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String k = "p" + String.format("%02d", i);
            made.add(k);
            get(s.put(ns, k, value("i", i), 0, 0, 0));
        }
        StorageKeys page = keys(s.list(ns, "p", 5));
        if (!page.ok() || !page.keys().equals(made.subList(0, 5)) || !page.more()) h.fail(s.kind() + ": the first page: " + page);
        page = keys(s.list(ns, "p09", 5));
        if (!page.ok() || !page.keys().equals(List.of("p10", "p11", "v", "w")) || page.more()) h.fail(s.kind() + ": the last page (p10, p11, v, w): " + page);
        var info = s.info().join();
        if (!info.ok() || info.counts().getOrDefault(ns, 0L) != 15) h.fail(s.kind() + ": the info should count 15 records in " + ns + ": " + info.counts() + " " + info.message());
    }

    /** 60 changes of one record made at once, with a read behind them: each comes after the one before, and the read sees the last. */
    static void contractOrder(GameTestHelper h, StorageBackend s, String ns) {
        List<CompletableFuture<StorageResult>> all = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            all.add(s.put(ns, "a", value("x", i), Storage.ANY_VERSION, 0, 0));
            all.add(s.put(ns, "b" + i % 7, value("x", i), Storage.ANY_VERSION, 0, 0));   // others at the same time
        }
        CompletableFuture<StorageResult> last = s.get(ns, "a");
        for (int i = 0; i < 60; i++) {
            StorageResult r = get(all.get(2 * i));
            if (!r.ok() || r.record().version() != i + 1 || r.record().getLong("x", -1) != i) h.fail(s.kind() + ": change " + i + " of one record was carried out as number " + (r.record() == null ? "?" : r.record().version() - 1) + ": " + r);
        }
        StorageResult r = get(last);
        if (!r.ok() || r.record().getLong("x", -1) != 59) h.fail(s.kind() + ": a read made after 60 changes should see the last: " + r);
    }

    /**
     * Two backends on one store (two servers): 2 x 150 adds of 1 at once must make 300; then 2 x 150 takes of 1 from 200
     * with a floor of 0 must succeed 200 times and end at 0.
     */
    static void contractConcurrency(GameTestHelper h, StorageBackend a, StorageBackend b, String ns) {
        List<CompletableFuture<StorageResult>> all = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            all.add(a.add(ns, "pot", "coins", 1, 0, null));
            all.add(b.add(ns, "pot", "coins", 1, 0, null));
        }
        for (CompletableFuture<StorageResult> f : all) if (!get(f).ok()) h.fail(a.kind() + ": a concurrent add failed: " + get(f));
        long total = get(a.get(ns, "pot")).record().getLong("coins", -1);
        if (total != 300) h.fail(a.kind() + ": 300 adds of 1 from two servers made " + total);
        get(a.put(ns, "purse", value("coins", 200), Storage.ANY_VERSION, 0, 0));
        all.clear();
        for (int i = 0; i < 150; i++) {
            all.add(a.add(ns, "purse", "coins", -1, 0, null));
            all.add(b.add(ns, "purse", "coins", -1, 0, null));
        }
        int ok = 0, refused = 0;
        for (CompletableFuture<StorageResult> f : all) {
            StorageResult r = get(f);
            if (r.ok()) ok++;
            else if (r.status() == StorageResult.Status.BELOW_FLOOR) refused++;
            else h.fail(a.kind() + ": a concurrent take failed: " + r);
        }
        long left = get(b.get(ns, "purse")).record().getLong("coins", -1);
        if (ok != 200 || refused != 100 || left != 0) h.fail(a.kind() + ": 300 takes of 1 from 200 by two servers: " + ok + " taken, " + refused + " refused, " + left + " left (200, 100, 0 expected)");
        // version numbers never repeat: every change of the pot made one
        long version = get(a.get(ns, "pot")).record().version();
        if (version != 300) h.fail(a.kind() + ": 300 changes should make version 300, not " + version);
    }
}
