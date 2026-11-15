package net.camacraft.camafy.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Records in a MariaDB or MySQL database (0.1.98), through the MariaDB Connector/J driver Camafy bundles (LGPL-2.1; it
 * speaks to MySQL as well). One table, {@code <tablePrefix>records}, made when it is missing:
 * <pre>{@code namespace VARCHAR(64), record_key VARCHAR(128), value MEDIUMTEXT (the JSON), version BIGINT, updated BIGINT,
 * PRIMARY KEY (namespace, record_key)}</pre>
 * A put with a version is {@code UPDATE ... WHERE version = ?}; an add, a transfer and a put without a version are one
 * transaction each that locks the rows it reads ({@code SELECT ... FOR UPDATE}), so servers sharing the database never
 * lose each other's changes and money never goes below its floor. Calls run on a pool of threads of their own, each with
 * its own connection (made again when it breaks); a deadlock or a race to make the same record is tried again.
 *
 * @since 0.1.98
 */
public final class DatabaseBackend implements StorageBackend {

    /** How to reach the database. */
    public record Settings(String url, String user, String password, String tablePrefix, int poolSize) {
        public Settings {
            url = url == null ? "" : url.trim();
            user = user == null ? "" : user;
            password = password == null ? "" : password;
            tablePrefix = tablePrefix == null ? "" : tablePrefix.trim();
            poolSize = Math.max(1, Math.min(32, poolSize));
        }

        /** The url as the driver takes it: {@code jdbc:mysql:} becomes {@code jdbc:mariadb:}, a bare {@code host/db} gets the scheme. */
        public String driverUrl() {
            String u = url;
            if (u.regionMatches(true, 0, "jdbc:mysql:", 0, 11)) u = "jdbc:mariadb:" + u.substring(11);
            else if (u.regionMatches(true, 0, "mysql://", 0, 8) || u.regionMatches(true, 0, "mariadb://", 0, 10)) u = "jdbc:mariadb://" + u.substring(u.indexOf("://") + 3);
            else if (!u.regionMatches(true, 0, "jdbc:", 0, 5)) u = "jdbc:mariadb://" + u;
            return u;
        }

        /** The url for people: without a password or user it may carry in its options. */
        public String safe() {
            String u = driverUrl();
            int q = u.indexOf('?');
            if (q < 0) return u;
            StringBuilder out = new StringBuilder(u.substring(0, q));
            char sep = '?';
            for (String option : u.substring(q + 1).split("&")) {
                String name = option.contains("=") ? option.substring(0, option.indexOf('=')) : option;
                if (name.toLowerCase(Locale.ROOT).contains("password") || name.equalsIgnoreCase("user")) continue;
                out.append(sep).append(option);
                sep = '&';
            }
            return out.toString();
        }

        /** Tells two configurations apart without keeping the password in memory as text twice. */
        String identity() {
            try {
                byte[] h = MessageDigest.getInstance("SHA-256").digest(password.getBytes(StandardCharsets.UTF_8));
                return driverUrl() + "|" + user + "|" + tablePrefix + "|" + poolSize + "|" + HexFormat.of().formatHex(h, 0, 8);
            } catch (NoSuchAlgorithmException e) {
                return driverUrl() + "|" + user + "|" + tablePrefix + "|" + poolSize + "|" + password.hashCode();
            }
        }
    }

    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9_]{0,40}");
    private static final AtomicInteger THREADS = new AtomicInteger();
    private static final int DUPLICATE_KEY = 1062, DEADLOCK = 1213, LOCK_WAIT = 1205;
    private static volatile Driver driver;

    private final Settings settings;
    private final String table;
    @Nullable
    private final String badSettings;
    private final ExecutorService pool;
    private final ThreadLocal<Connection> connection = new ThreadLocal<>();
    private final ThreadLocal<long[]> lastUse = ThreadLocal.withInitial(() -> new long[1]);
    private final Set<Connection> open = ConcurrentHashMap.newKeySet();
    private volatile boolean tableReady;
    private volatile long lastConnectFailure;
    private volatile String lastConnectError = "";

    public DatabaseBackend(Settings settings) {
        this.settings = settings;
        this.table = settings.tablePrefix() + "records";
        String bad = null;
        if (!PREFIX.matcher(settings.tablePrefix()).matches()) bad = "[storage.database] tablePrefix '" + settings.tablePrefix() + "' may hold only letters, digits and _ (40 at most)";
        else if (settings.url().isEmpty()) bad = "[storage.database] url is empty";
        this.badSettings = bad;
        this.pool = Executors.newFixedThreadPool(settings.poolSize(), r -> {
            Thread t = new Thread(r, "Camafy storage database #" + THREADS.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public Settings settings() {
        return settings;
    }

    @Override
    public String kind() {
        return "database";
    }

    @Override
    public String describe() {
        return "the database " + settings.safe() + " (table " + table + ", user " + settings.user() + ")";
    }

    @Override
    public boolean shared() {
        return true;
    }

    // ------------------------------------------------------------------ connections

    private static Driver driver() throws SQLException {
        Driver d = driver;
        if (d != null) return d;
        try {
            d = new org.mariadb.jdbc.Driver();
        } catch (LinkageError e) {
            throw new SQLNonTransientConnectionException("the MariaDB driver isn't in this Camafy jar (" + e + ")", "08001");
        }
        driver = d;
        return d;
    }

    private Connection connection() throws SQLException {
        Connection c = connection.get();
        long now = System.currentTimeMillis();
        if (c != null) {
            boolean fresh = now - lastUse.get()[0] < 30_000;
            if (!c.isClosed() && (fresh || c.isValid(3))) {
                lastUse.get()[0] = now;
                if (!tableReady) makeTable(c);
                return c;
            }
            drop(c);
        }
        if (now - lastConnectFailure < 2000) throw new SQLNonTransientConnectionException(lastConnectError, "08001");
        Properties p = new Properties();
        p.setProperty("user", settings.user());
        p.setProperty("password", settings.password());
        String url = settings.driverUrl();
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.contains("connecttimeout")) p.setProperty("connectTimeout", "5000");
        if (!lower.contains("sockettimeout")) p.setProperty("socketTimeout", "30000");
        try {
            c = driver().connect(url, p);
            if (c == null) throw new SQLNonTransientConnectionException("the url isn't a MariaDB or MySQL one: " + settings.safe(), "08001");
            c.setAutoCommit(true);
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        } catch (SQLException e) {
            lastConnectFailure = System.currentTimeMillis();
            lastConnectError = "the database can't be reached (" + settings.safe() + "): " + oneLine(e);
            throw new SQLNonTransientConnectionException(lastConnectError, "08001", e);
        }
        open.add(c);
        connection.set(c);
        lastUse.get()[0] = now;
        if (!tableReady) makeTable(c);
        return c;
    }

    private synchronized void makeTable(Connection c) throws SQLException {
        if (tableReady) return;
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS `" + table + "` ("
                    + "`namespace` VARCHAR(64) NOT NULL, "
                    + "`record_key` VARCHAR(128) NOT NULL, "
                    + "`value` MEDIUMTEXT NOT NULL, "
                    + "`version` BIGINT NOT NULL, "
                    + "`updated` BIGINT NOT NULL, "
                    + "PRIMARY KEY (`namespace`, `record_key`)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
        }
        tableReady = true;
    }

    private void drop(@Nullable Connection c) {
        if (c == null) return;
        open.remove(c);
        if (connection.get() == c) connection.remove();
        try {
            c.close();
        } catch (SQLException ignored) {
            // gone anyway
        }
    }

    private static boolean connectionError(SQLException e) {
        String state = e.getSQLState();
        return (state != null && state.startsWith("08")) || e instanceof SQLNonTransientConnectionException
                || e instanceof SQLTransientConnectionException || e instanceof SQLRecoverableException;
    }

    private static boolean retryable(SQLException e) {
        int code = e.getErrorCode();
        return code == DEADLOCK || code == LOCK_WAIT || code == DUPLICATE_KEY || "40001".equals(e.getSQLState());
    }

    private static String oneLine(Throwable e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        int nl = m.indexOf('\n');
        return nl < 0 ? m : m.substring(0, nl);
    }

    // ------------------------------------------------------------------ the call runner

    private interface Sql<T> {
        T run(Connection c) throws SQLException;
    }

    /** Runs {@code work} on a pool thread with its connection; a broken connection is made again once, a deadlock retried. */
    private <T> CompletableFuture<T> call(Sql<T> work, Function<String, T> unavailable, Function<String, T> failed) {
        if (badSettings != null) return CompletableFuture.completedFuture(failed.apply(badSettings));
        try {
            return CompletableFuture.supplyAsync(() -> {
                for (int attempt = 0; ; attempt++) {
                    Connection c;
                    try {
                        c = connection();
                    } catch (SQLException e) {
                        return unavailable.apply(oneLine(e));
                    }
                    try {
                        return work.run(c);
                    } catch (SQLException e) {
                        rollback(c);
                        if (connectionError(e)) {
                            drop(c);
                            if (attempt < 1) continue;
                            return unavailable.apply("the database can't be reached: " + oneLine(e));
                        }
                        if (retryable(e) && attempt < 6) {
                            sleep(5 + ThreadLocalRandom.current().nextInt(20 << Math.min(attempt, 4)));
                            continue;
                        }
                        return failed.apply("the database refused it: " + oneLine(e));
                    } catch (RuntimeException e) {
                        rollback(c);
                        return failed.apply(oneLine(e));
                    }
                }
            }, pool);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.completedFuture(unavailable.apply("the database connection was closed"));
        }
    }

    private CompletableFuture<StorageResult> record(String ns, String key, Sql<StorageResult> work) {
        return call(work, m -> StorageResult.of(StorageResult.Status.UNAVAILABLE, ns, key, m), m -> StorageResult.of(StorageResult.Status.FAILED, ns, key, m));
    }

    /** Runs {@code work} as one transaction (committed when it returns, rolled back when it throws). */
    private static <T> T transaction(Connection c, Sql<T> work) throws SQLException {
        c.setAutoCommit(false);
        try {
            T out = work.run(c);
            c.commit();
            return out;
        } catch (SQLException | RuntimeException e) {
            rollback(c);
            throw e;
        } finally {
            try {
                c.setAutoCommit(true);
            } catch (SQLException ignored) {
                // a broken connection is dropped by the caller
            }
        }
    }

    private static void rollback(Connection c) {
        try {
            if (!c.getAutoCommit()) c.rollback();
        } catch (SQLException ignored) {
            // nothing to roll back, or the connection is gone
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ rows

    private StoredRecord read(Connection c, String ns, String key, boolean forUpdate) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT `value`, `version`, `updated` FROM `" + table
                + "` WHERE `namespace` = ? AND `record_key` = ?" + (forUpdate ? " FOR UPDATE" : ""))) {
            s.setString(1, ns);
            s.setString(2, key);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) return StoredRecord.absent(ns, key);
                return row(ns, key, r.getString(1), r.getLong(2), r.getLong(3));
            }
        }
    }

    private static StoredRecord row(String ns, String key, String value, long version, long updated) throws SQLException {
        try {
            return StoredRecord.of(ns, key, JsonParser.parseString(value).getAsJsonObject(), version, updated);
        } catch (RuntimeException e) {
            throw new SQLException("the record " + ns + "/" + key + " in the database isn't a JSON object; mend it by hand (" + oneLine(e) + ")", "22000");
        }
    }

    /** Writes a record whose row this transaction holds (or knows is missing). */
    private void write(Connection c, StoredRecord current, StoredRecord next) throws SQLException {
        if (current.exists()) {
            try (PreparedStatement s = c.prepareStatement("UPDATE `" + table + "` SET `value` = ?, `version` = ?, `updated` = ? WHERE `namespace` = ? AND `record_key` = ?")) {
                s.setString(1, next.raw().toString());
                s.setLong(2, next.version());
                s.setLong(3, next.updated());
                s.setString(4, next.namespace());
                s.setString(5, next.key());
                s.executeUpdate();
            }
        } else {
            insert(c, next);
        }
    }

    private void insert(Connection c, StoredRecord next) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO `" + table + "` (`namespace`, `record_key`, `value`, `version`, `updated`) VALUES (?, ?, ?, ?, ?)")) {
            s.setString(1, next.namespace());
            s.setString(2, next.key());
            s.setString(3, next.raw().toString());
            s.setLong(4, next.version());
            s.setLong(5, next.updated());
            s.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ calls

    @Override
    public CompletableFuture<StorageResult> get(String ns, String key) {
        return record(ns, key, c -> StorageResult.ok(read(c, ns, key, false)));
    }

    @Override
    public CompletableFuture<StorageResult> put(String ns, String key, JsonObject value, long expected, long version, long updated) {
        JsonObject copy = value.deepCopy();
        return record(ns, key, c -> {
            long when = updated > 0 ? updated : System.currentTimeMillis();
            if (expected > 0) {
                // compare-and-set in one statement
                long next = version > expected ? version : expected + 1;
                try (PreparedStatement s = c.prepareStatement("UPDATE `" + table + "` SET `value` = ?, `version` = ?, `updated` = ? WHERE `namespace` = ? AND `record_key` = ? AND `version` = ?")) {
                    s.setString(1, copy.toString());
                    s.setLong(2, next);
                    s.setLong(3, when);
                    s.setString(4, ns);
                    s.setString(5, key);
                    s.setLong(6, expected);
                    if (s.executeUpdate() == 1) return StorageResult.ok(StoredRecord.of(ns, key, copy, next, when));
                }
                return StorageResult.conflict(read(c, ns, key, false));
            }
            if (expected == 0) {
                StoredRecord made = StoredRecord.of(ns, key, copy, Math.max(1, version), when);
                try {
                    insert(c, made);
                    return StorageResult.ok(made);
                } catch (SQLException e) {
                    if (e.getErrorCode() != DUPLICATE_KEY && !"23000".equals(e.getSQLState())) throw e;
                    return StorageResult.conflict(read(c, ns, key, false));
                }
            }
            return transaction(c, t -> {
                StoredRecord current = read(t, ns, key, true);
                long next = version > current.version() ? version : current.version() + 1;
                StoredRecord written = StoredRecord.of(ns, key, copy, next, when);
                write(t, current, written);
                return StorageResult.ok(written);
            });
        });
    }

    @Override
    public CompletableFuture<StorageResult> delete(String ns, String key, long expected) {
        return record(ns, key, c -> {
            if (expected == Storage.ANY_VERSION) {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM `" + table + "` WHERE `namespace` = ? AND `record_key` = ?")) {
                    s.setString(1, ns);
                    s.setString(2, key);
                    s.executeUpdate();
                }
                return StorageResult.ok(StoredRecord.absent(ns, key));
            }
            if (expected > 0) {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM `" + table + "` WHERE `namespace` = ? AND `record_key` = ? AND `version` = ?")) {
                    s.setString(1, ns);
                    s.setString(2, key);
                    s.setLong(3, expected);
                    if (s.executeUpdate() == 1) return StorageResult.ok(StoredRecord.absent(ns, key));
                }
            }
            StoredRecord current = read(c, ns, key, false);
            return current.version() == expected ? StorageResult.ok(current) : StorageResult.conflict(current);
        });
    }

    @Override
    public CompletableFuture<StorageKeys> list(String ns, String after, int limit) {
        return call(c -> {
            List<String> keys = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT `record_key` FROM `" + table + "` WHERE `namespace` = ? AND `record_key` > ? ORDER BY `record_key` LIMIT ?")) {
                s.setString(1, ns);
                s.setString(2, after);
                s.setInt(3, limit + 1);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) keys.add(r.getString(1));
                }
            }
            boolean more = keys.size() > limit;
            return StorageKeys.ok(more ? keys.subList(0, limit) : keys, more);
        }, m -> StorageKeys.failed(StorageResult.Status.UNAVAILABLE, m), m -> StorageKeys.failed(StorageResult.Status.FAILED, m));
    }

    @Override
    public CompletableFuture<StorageResult> add(String ns, String key, String field, long delta, long floor, @Nullable JsonObject also) {
        JsonObject alsoCopy = also == null ? null : also.deepCopy();
        return record(ns, key, c -> transaction(c, t -> {
            StoredRecord current = read(t, ns, key, true);
            Mutations.Computed m = Mutations.add(current.raw(), field, delta, floor, alsoCopy);
            if (m.status() == StorageResult.Status.BELOW_FLOOR) return StorageResult.belowFloor(current, m.message());
            if (!m.ok()) return new StorageResult(m.status(), current, m.message(), null);
            StoredRecord written = StoredRecord.of(ns, key, m.value(), current.version() + 1, System.currentTimeMillis());
            write(t, current, written);
            return StorageResult.ok(written);
        }));
    }

    @Override
    public CompletableFuture<StorageResult> transfer(String ns, String from, String to, String field, long amount, long floor,
                                                     @Nullable JsonObject alsoFrom, @Nullable JsonObject alsoTo) {
        JsonObject af = alsoFrom == null ? null : alsoFrom.deepCopy(), at = alsoTo == null ? null : alsoTo.deepCopy();
        return record(ns, from, c -> transaction(c, t -> {
            // both rows locked in one order, so two transfers between the same two never wait on each other in a circle
            Map<String, StoredRecord> rows = new LinkedHashMap<>();
            try (PreparedStatement s = t.prepareStatement("SELECT `record_key`, `value`, `version`, `updated` FROM `" + table
                    + "` WHERE `namespace` = ? AND `record_key` IN (?, ?) ORDER BY `record_key` FOR UPDATE")) {
                s.setString(1, ns);
                s.setString(2, from);
                s.setString(3, to);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) rows.put(r.getString(1), row(ns, r.getString(1), r.getString(2), r.getLong(3), r.getLong(4)));
                }
            }
            StoredRecord a = rows.getOrDefault(from, StoredRecord.absent(ns, from)), b = rows.getOrDefault(to, StoredRecord.absent(ns, to));
            Mutations.Computed ca = Mutations.add(a.raw(), field, -amount, floor, af);
            if (ca.status() == StorageResult.Status.BELOW_FLOOR) return StorageResult.belowFloor(a, ca.message());
            if (!ca.ok()) return new StorageResult(ca.status(), a, ca.message(), null);
            Mutations.Computed cb = Mutations.add(b.raw(), field, amount, Long.MIN_VALUE, at);
            if (!cb.ok()) return new StorageResult(cb.status(), a, "the payee's " + cb.message(), null);
            long now = System.currentTimeMillis();
            StoredRecord a2 = StoredRecord.of(ns, from, ca.value(), a.version() + 1, now);
            StoredRecord b2 = StoredRecord.of(ns, to, cb.value(), b.version() + 1, now);
            write(t, a, a2);
            write(t, b, b2);
            return StorageResult.ok(a2, b2);
        }));
    }

    @Override
    public CompletableFuture<StorageInfo> info() {
        long start = System.nanoTime();
        return call(c -> {
            Map<String, Long> counts = new LinkedHashMap<>();
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT `namespace`, COUNT(*) FROM `" + table + "` GROUP BY `namespace` ORDER BY `namespace`")) {
                while (r.next()) counts.put(r.getString(1), r.getLong(2));
            }
            return new StorageInfo(StorageResult.Status.OK, "", describe(), counts, (System.nanoTime() - start) / 1_000_000);
        }, m -> StorageInfo.failed(StorageResult.Status.UNAVAILABLE, describe(), m), m -> StorageInfo.failed(StorageResult.Status.FAILED, describe(), m));
    }

    @Override
    public void close() {
        pool.shutdown();
        try {
            pool.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        for (Connection c : open) {
            try {
                c.close();
            } catch (SQLException ignored) {
                // closing anyway
            }
        }
        open.clear();
    }
}
