package net.camacraft.camafy.gametest.economy;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.economy.Economy;
import net.camacraft.camafy.economy.EconomyProvider;
import net.camacraft.camafy.economy.EconomyReason;
import net.camacraft.camafy.economy.EconomyResult;
import net.camacraft.camafy.economy.StandInEconomy;
import net.camacraft.camafy.storage.Storage;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Camafy 0.1.96's economy hook and its stand-in: paying, charging and refusing, a file another server changed read
 * fresh, a broken file never overwritten, a change waiting for another server's lock, a transfer both or neither, the
 * checks every provider can count on, a registered economy taking over, and the balances for an import. The stand-in
 * works on a thread of its own; the tests wait for its answers (a few milliseconds).
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class EconomyGameTests {
    private static final String FLOOR = "weather_floor";
    private static final EconomyReason WHY = EconomyReason.of("camafy", "camafy:test", "gametest");

    private static EconomyResult get(CompletableFuture<EconomyResult> f) {
        try {
            return f.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            return EconomyResult.failed("no answer: " + e);
        }
    }

    /** Where the stand-in keeps a balance: since 0.1.98 a record of the shared storage, else the 0.1.96 file. */
    private static Path file(UUID id) {
        if (StandInEconomy.onStorage()) return Storage.localFolder().resolve(StandInEconomy.NAMESPACE).resolve(id + ".json");
        return StandInEconomy.directory().resolve(id + ".json");
    }

    /** A balance as another server would write it, in the store in use. */
    private static String fileWith(UUID id, long balance, long version) {
        if (!StandInEconomy.onStorage()) return "{\"uuid\": \"" + id + "\", \"balance\": " + balance + "}";
        return "{\"namespace\": \"" + StandInEconomy.NAMESPACE + "\", \"key\": \"" + id + "\", \"version\": " + version
                + ", \"updated\": " + System.currentTimeMillis() + ", \"value\": {\"uuid\": \"" + id + "\", \"balance\": " + balance + "}}";
    }

    private static void clean(UUID... ids) {
        for (UUID id : ids) {
            try {
                Files.deleteIfExists(file(id));
            } catch (Exception ignored) {
                // a test's file left behind is harmless
            }
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void theStandInPaysChargesAndRefuses(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        if (Economy.provider() != StandInEconomy.INSTANCE) h.fail("the stand-in is not the economy: " + Economy.provider());
        EconomyResult r = get(Economy.deposit(id, 100, WHY));
        if (!r.ok() || r.balance() != 100) h.fail("a deposit of 100 on nothing should leave 100: " + r);
        r = get(Economy.withdraw(id, 30, WHY));
        if (!r.ok() || r.balance() != 70) h.fail("a withdrawal of 30 should leave 70: " + r);
        r = get(Economy.withdraw(id, 100, WHY));
        if (r.status() != EconomyResult.Status.INSUFFICIENT_FUNDS || r.balance() != 70) h.fail("a withdrawal of 100 from 70 should be refused with 70: " + r);
        r = get(Economy.balance(id));
        if (!r.ok() || r.balance() != 70) h.fail("the balance after a refusal should be 70: " + r);
        if (Economy.cachedOr(id, -1) != 70) h.fail("the cached balance should be 70, not " + Economy.cachedOr(id, -1));
        r = get(Economy.set(id, 0, WHY));
        if (!r.ok() || r.balance() != 0) h.fail("a set to 0 should leave 0: " + r);
        clean(id);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void aFileAnotherServerChangedIsReadFresh(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        get(Economy.deposit(id, 10, WHY));
        try {
            Files.writeString(file(id), fileWith(id, 500, 9), StandardCharsets.UTF_8);
        } catch (Exception e) {
            h.fail("could not write the file: " + e);
        }
        EconomyResult r = get(Economy.balance(id));
        if (!r.ok() || r.balance() != 500) h.fail("a balance another server wrote should be read: " + r);
        r = get(Economy.deposit(id, 1, WHY));
        if (!r.ok() || r.balance() != 501) h.fail("a change should start from what is on disk (501): " + r);
        clean(id);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void aBrokenFileIsNeverOverwritten(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        String broken = "{\"uuid\": \"" + id + "\", \"balance\": 4";
        try {
            Files.createDirectories(file(id).getParent());
            Files.writeString(file(id), broken, StandardCharsets.UTF_8);
        } catch (Exception e) {
            h.fail("could not write the file: " + e);
        }
        EconomyResult r = get(Economy.deposit(id, 5, WHY));
        if (r.status() != EconomyResult.Status.FAILED) h.fail("a deposit onto a file that can't be read should fail: " + r);
        try {
            if (!Files.readString(file(id), StandardCharsets.UTF_8).equals(broken)) h.fail("the broken file was overwritten");
        } catch (Exception e) {
            h.fail("the broken file is gone: " + e);
        }
        clean(id);
        h.succeed();
    }

    // its own batch, for the same reason as the storage tests' lock test
    @GameTest(template = FLOOR, batch = "camafy_economy_lock")
    public static void aChangeWaitsForAnotherServersLock(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        Path lockFile = file(id).resolveSibling(".lock");
        CompletableFuture<EconomyResult> f;
        try {
            Files.createDirectories(lockFile.getParent());
            try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                FileLock held = channel.lock();   // what another server's change holds
                f = Economy.deposit(id, 7, WHY);
                Thread.sleep(300);
                if (f.isDone()) h.fail("a change went ahead while the folder was locked: " + f.getNow(null));
                held.release();
            }
        } catch (Exception e) {
            h.fail("the lock could not be taken: " + e);
            return;
        }
        EconomyResult r = get(f);
        if (!r.ok() || r.balance() != 7) h.fail("the change should go ahead once the lock is free: " + r);
        clean(id);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void aTransferIsBothOrNeither(GameTestHelper h) {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        get(Economy.deposit(a, 50, WHY));
        EconomyResult r = get(Economy.transfer(a, b, 80, WHY));
        if (r.status() != EconomyResult.Status.INSUFFICIENT_FUNDS) h.fail("a transfer of 80 from 50 should be refused: " + r);
        if (get(Economy.balance(a)).balance() != 50 || get(Economy.balance(b)).balance() != 0) h.fail("a refused transfer moved money");
        r = get(Economy.transfer(a, b, 30, WHY));
        if (!r.ok() || r.balance() != 20) h.fail("a transfer of 30 should leave the payer 20: " + r);
        if (get(Economy.balance(b)).balance() != 30) h.fail("the payee should have 30");
        if (get(Economy.transfer(a, a, 1, WHY)).status() != EconomyResult.Status.INVALID_AMOUNT) h.fail("a transfer to oneself should be refused");
        clean(a, b);
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void everyProviderGetsCheckedCalls(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        if (get(Economy.deposit(id, 0, WHY)).status() != EconomyResult.Status.INVALID_AMOUNT) h.fail("a deposit of 0 should be refused");
        if (get(Economy.withdraw(id, -5, WHY)).status() != EconomyResult.Status.INVALID_AMOUNT) h.fail("a withdrawal below zero should be refused");
        if (get(Economy.deposit(id, 5, EconomyReason.of("camafy", "", ""))).status() != EconomyResult.Status.INVALID_AMOUNT) h.fail("a change without a key should be refused");
        if (Files.exists(file(id))) h.fail("a refused call reached the stand-in");
        h.succeed();
    }

    /** An economy mod's provider takes over from the stand-in and gives it back when it is taken away. */
    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void aRegisteredEconomyTakesOver(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        long[] seen = {0};
        EconomyProvider fake = new EconomyProvider() {
            public String id() { return "camafy:test"; }
            public String currencySingular() { return "gem"; }
            public String currencyPlural() { return "gems"; }
            public CompletableFuture<EconomyResult> balance(UUID p) { return CompletableFuture.completedFuture(EconomyResult.ok(seen[0])); }
            public CompletableFuture<EconomyResult> deposit(UUID p, long amount, EconomyReason r) { seen[0] += amount; return CompletableFuture.completedFuture(EconomyResult.ok(seen[0])); }
            public CompletableFuture<EconomyResult> withdraw(UUID p, long amount, EconomyReason r) { return CompletableFuture.completedFuture(EconomyResult.insufficient(seen[0])); }
            public CompletableFuture<EconomyResult> set(UUID p, long amount, EconomyReason r) { seen[0] = amount; return CompletableFuture.completedFuture(EconomyResult.ok(amount)); }
            public CompletableFuture<EconomyResult> transfer(UUID f, UUID t, long amount, EconomyReason r) { throw new IllegalStateException("not here"); }
        };
        Economy.register(fake);
        try {
            if (Economy.provider() != fake || Economy.standInActive()) h.fail("the registered economy is not in use");
            if (!Economy.format(2).equals("2 gems")) h.fail("the currency should be the economy's: " + Economy.format(2));
            EconomyResult r = get(Economy.deposit(id, 12, WHY));
            if (!r.ok() || seen[0] != 12 || Files.exists(file(id))) h.fail("a deposit should reach the registered economy, not the stand-in: " + r);
            if (get(Economy.transfer(id, UUID.randomUUID(), 1, WHY)).status() != EconomyResult.Status.FAILED) h.fail("a provider's exception should come back as FAILED");
        } finally {
            Economy.unregister(fake);
        }
        if (Economy.provider() != StandInEconomy.INSTANCE) h.fail("the stand-in did not take over again");
        h.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void theBalancesCanBeImportedOnce(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        get(Economy.deposit(id, 33, WHY));
        try {
            Map<UUID, Long> all = StandInEconomy.balances();
            if (!Long.valueOf(33).equals(all.get(id))) h.fail("the balances for an import should hold 33 for the test player: " + all.get(id));
            boolean before = StandInEconomy.imported();
            if (!StandInEconomy.markImported("camafy:test") || !StandInEconomy.imported()) h.fail("the import note was not written");
            if (!before && StandInEconomy.onStorage()) Storage.delete(StandInEconomy.META, "imported", Storage.ANY_VERSION).get(10, TimeUnit.SECONDS);
            else if (!before) Files.deleteIfExists(StandInEconomy.directory().resolve("imported.json"));
        } catch (Exception e) {
            h.fail("the balances could not be read: " + e);
        }
        clean(id);
        h.succeed();
    }

    /** 0.1.98: the balances are records of the shared storage, and a change is one step there. */
    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void theBalancesAreOnTheSharedStorage(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        if (!StandInEconomy.onStorage()) h.fail("the stand-in should keep its balances on the shared storage by default");
        get(Economy.deposit(id, 40, WHY));
        try {
            StorageResult r = Storage.get(StandInEconomy.NAMESPACE, id.toString()).get(10, TimeUnit.SECONDS);
            if (r.record().getLong("balance", -1) != 40 || !r.record().getString("reason", "").equals("camafy:test")) h.fail("the record should hold the balance and the reason: " + r);
        } catch (Exception e) {
            h.fail("the record could not be read: " + e);
        }
        if (Files.exists(StandInEconomy.directory().resolve(id + ".json"))) h.fail("a 0.1.96 file was written beside the shared storage");
        h.succeed();
    }

    /** 0.1.98: with [economy] onSharedStorage off the stand-in keeps its 0.1.96 files. */
    @GameTest(template = FLOOR, batch = "camafy_economy")
    public static void switchedOffTheFilesOf0196AreUsed(GameTestHelper h) {
        UUID id = UUID.randomUUID();
        System.setProperty("camafy.economyStorage", "false");
        try {
            EconomyResult r = get(Economy.deposit(id, 12, WHY));
            if (!r.ok() || r.balance() != 12) h.fail("a deposit with the switch off: " + r);
            if (!Files.exists(StandInEconomy.directory().resolve(id + ".json"))) h.fail("the switch off should write the 0.1.96 file");
            try {
                Files.deleteIfExists(StandInEconomy.directory().resolve(id + ".json"));
            } catch (Exception ignored) {
                // left behind is harmless
            }
        } finally {
            System.clearProperty("camafy.economyStorage");
        }
        h.succeed();
    }
}
