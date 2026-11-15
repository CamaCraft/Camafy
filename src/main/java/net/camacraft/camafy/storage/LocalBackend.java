package net.camacraft.camafy.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.util.io.JsonStore;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

/**
 * Records as files (0.1.98): {@code <folder>/<namespace>/<key>.json}, each
 * <pre>{@code {"namespace": "camafy.economy", "key": "<uuid>", "version": 3, "updated": 1763030000000, "value": {...}}}</pre>
 * Reads take the file as it is (a file is only ever replaced whole, in one step). Every change holds the namespace's
 * lock file ({@code .lock}, an operating-system lock, and a lock of this process for the same file, so two backends on
 * one folder in one game wait for each other too), reads the record fresh, writes the new one to a temporary file and
 * moves it into place: servers on one machine that share the folder never lose each other's changes. A file that can't
 * be read is never overwritten: that record's calls fail until staff mend it. The work runs on two threads of its own.
 *
 * @since 0.1.98
 */
public final class LocalBackend implements StorageBackend {
    private static final String LOCK = ".lock";
    private static final long LOCK_WAIT_MS = 10_000;
    /** Locks of this process, one per lock file: the OS lock is the process's, so threads must also queue here. */
    private static final Map<Path, ReentrantLock> IN_PROCESS = new ConcurrentHashMap<>();
    private static final AtomicInteger THREADS = new AtomicInteger();

    private final Path root;
    private final boolean shared;
    private final ExecutorService io;

    /**
     * @param root   the folder that holds a folder per namespace
     * @param shared whether other servers may use the folder too (a folder named in the config): then this server's
     *               changes are announced to the network, and other servers' announcements are read again here
     */
    public LocalBackend(Path root, boolean shared) {
        this.root = root.toAbsolutePath().normalize();
        this.shared = shared;
        this.io = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "Camafy storage files #" + THREADS.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public Path root() {
        return root;
    }

    @Override
    public String kind() {
        return "local";
    }

    @Override
    public String describe() {
        return "the folder " + root;
    }

    @Override
    public boolean shared() {
        return shared;
    }

    private Path dir(String ns) {
        return root.resolve(ns);
    }

    private Path file(String ns, String key) {
        return dir(ns).resolve(key + ".json");
    }

    // ------------------------------------------------------------------ calls

    private interface Work<T> {
        T run() throws IOException;
    }

    private CompletableFuture<StorageResult> call(String ns, String key, Work<StorageResult> work) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return work.run();
                } catch (IOException | RuntimeException e) {
                    return StorageResult.of(StorageResult.Status.FAILED, ns, key, message(e));
                }
            }, io);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            return CompletableFuture.completedFuture(StorageResult.of(StorageResult.Status.UNAVAILABLE, ns, key, "the storage folder was closed"));
        }
    }

    @Override
    public CompletableFuture<StorageResult> get(String ns, String key) {
        return call(ns, key, () -> StorageResult.ok(read(ns, key)));
    }

    @Override
    public CompletableFuture<StorageResult> put(String ns, String key, JsonObject value, long expected, long version, long updated) {
        JsonObject copy = value.deepCopy();
        return call(ns, key, () -> locked(ns, () -> {
            StoredRecord current = read(ns, key);
            if (!matches(expected, current)) return StorageResult.conflict(current);
            long next = version > current.version() ? version : current.version() + 1;
            StoredRecord written = StoredRecord.of(ns, key, copy, next, updated > 0 ? updated : System.currentTimeMillis());
            write(written);
            return StorageResult.ok(written);
        }));
    }

    @Override
    public CompletableFuture<StorageResult> delete(String ns, String key, long expected) {
        return call(ns, key, () -> locked(ns, () -> {
            StoredRecord current = read(ns, key);
            if (!matches(expected, current)) return StorageResult.conflict(current);
            if (current.exists()) remove(file(ns, key));
            return StorageResult.ok(StoredRecord.absent(ns, key));
        }));
    }

    @Override
    public CompletableFuture<StorageKeys> list(String ns, String after, int limit) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    List<String> all = keys(ns);
                    List<String> page = new ArrayList<>();
                    boolean more = false;
                    for (String k : all) {
                        if (!after.isEmpty() && k.compareTo(after) <= 0) continue;
                        if (page.size() >= limit) {
                            more = true;
                            break;
                        }
                        page.add(k);
                    }
                    return StorageKeys.ok(page, more);
                } catch (IOException | RuntimeException e) {
                    return StorageKeys.failed(StorageResult.Status.FAILED, message(e));
                }
            }, io);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            return CompletableFuture.completedFuture(StorageKeys.failed(StorageResult.Status.UNAVAILABLE, "the storage folder was closed"));
        }
    }

    @Override
    public CompletableFuture<StorageResult> add(String ns, String key, String field, long delta, long floor, @Nullable JsonObject also) {
        JsonObject alsoCopy = also == null ? null : also.deepCopy();
        return call(ns, key, () -> locked(ns, () -> {
            StoredRecord current = read(ns, key);
            Mutations.Computed c = Mutations.add(current.raw(), field, delta, floor, alsoCopy);
            if (c.status() == StorageResult.Status.BELOW_FLOOR) return StorageResult.belowFloor(current, c.message());
            if (!c.ok()) return new StorageResult(c.status(), current, c.message(), null);
            StoredRecord written = StoredRecord.of(ns, key, c.value(), current.version() + 1, System.currentTimeMillis());
            write(written);
            return StorageResult.ok(written);
        }));
    }

    @Override
    public CompletableFuture<StorageResult> transfer(String ns, String from, String to, String field, long amount, long floor,
                                                     @Nullable JsonObject alsoFrom, @Nullable JsonObject alsoTo) {
        JsonObject af = alsoFrom == null ? null : alsoFrom.deepCopy(), at = alsoTo == null ? null : alsoTo.deepCopy();
        return call(ns, from, () -> locked(ns, () -> {
            StoredRecord a = read(ns, from), b = read(ns, to);
            Mutations.Computed ca = Mutations.add(a.raw(), field, -amount, floor, af);
            if (ca.status() == StorageResult.Status.BELOW_FLOOR) return StorageResult.belowFloor(a, ca.message());
            if (!ca.ok()) return new StorageResult(ca.status(), a, ca.message(), null);
            Mutations.Computed cb = Mutations.add(b.raw(), field, amount, Long.MIN_VALUE, at);
            if (!cb.ok()) return new StorageResult(cb.status(), a, "the payee's " + cb.message(), null);
            long now = System.currentTimeMillis();
            StoredRecord a2 = StoredRecord.of(ns, from, ca.value(), a.version() + 1, now);
            StoredRecord b2 = StoredRecord.of(ns, to, cb.value(), b.version() + 1, now);
            write(a2);
            try {
                write(b2);
            } catch (IOException e) {
                // both or neither: the payer's record back as it was (as a newer version), or gone again
                if (a.exists()) write(StoredRecord.of(ns, from, a.raw(), a2.version() + 1, now));
                else remove(file(ns, from));
                throw e;
            }
            return StorageResult.ok(a2, b2);
        }));
    }

    @Override
    public CompletableFuture<StorageInfo> info() {
        long start = System.nanoTime();
        try {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    Map<String, Long> counts = new LinkedHashMap<>();
                    if (Files.isDirectory(root)) {
                        try (Stream<Path> dirs = Files.list(root)) {
                            for (Path d : dirs.toList()) {
                                String ns = d.getFileName().toString();
                                if (!Files.isDirectory(d) || !ns.equals(StorageNames.namespace(ns))) continue;
                                counts.put(ns, (long) keys(ns).size());
                            }
                        }
                    }
                    return new StorageInfo(StorageResult.Status.OK, "", describe(), counts, (System.nanoTime() - start) / 1_000_000);
                } catch (IOException | RuntimeException e) {
                    return StorageInfo.failed(StorageResult.Status.FAILED, describe(), message(e));
                }
            }, io);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            return CompletableFuture.completedFuture(StorageInfo.failed(StorageResult.Status.UNAVAILABLE, describe(), "the storage folder was closed"));
        }
    }

    @Override
    public void close() {
        io.shutdown();
        try {
            io.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ files

    private static boolean matches(long expected, StoredRecord current) {
        return expected == Storage.ANY_VERSION || expected == current.version();
    }

    /** Every key in a namespace's folder, sorted. */
    private List<String> keys(String ns) throws IOException {
        Path d = dir(ns);
        if (!Files.isDirectory(d)) return List.of();
        List<String> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(d)) {
            for (Path f : files.toList()) {
                String name = f.getFileName().toString();
                if (!name.endsWith(".json")) continue;
                String stem = name.substring(0, name.length() - 5);
                if (stem.equals(StorageNames.key(stem))) out.add(stem);
            }
        }
        Collections.sort(out);
        return out;
    }

    /** The record in its file, or an absent one. A file that can't be read is an error, never an absent record. */
    StoredRecord read(String ns, String key) throws IOException {
        Path f = file(ns, key);
        String text = null;
        for (int attempt = 0; text == null; attempt++) {
            try {
                text = Files.readString(f, StandardCharsets.UTF_8);
            } catch (NoSuchFileException e) {
                return StoredRecord.absent(ns, key);
            } catch (FileSystemException e) {
                // Windows: a file being moved into place by another server is not readable for a moment
                if (!Files.exists(f)) return StoredRecord.absent(ns, key);
                if (attempt >= 40) throw e;
                pause();
            }
        }
        try {
            JsonObject o = JsonParser.parseString(text).getAsJsonObject();
            JsonElement v = o.get("value");
            if (v == null || !v.isJsonObject()) throw new IllegalStateException("it has no value");
            long version = o.get("version").getAsLong();
            if (version < 1) throw new IllegalStateException("its version is below 1");
            long updated = o.has("updated") ? o.get("updated").getAsLong() : 0;
            return StoredRecord.of(ns, key, v.getAsJsonObject(), version, updated);
        } catch (RuntimeException e) {
            throw new IOException("the record file " + ns + "/" + key + ".json can't be read (" + e.getMessage() + "); mend it by hand", e);
        }
    }

    private void write(StoredRecord r) throws IOException {
        Path d = dir(r.namespace());
        Files.createDirectories(d);
        JsonObject o = new JsonObject();
        o.addProperty("namespace", r.namespace());
        o.addProperty("key", r.key());
        o.addProperty("version", r.version());
        o.addProperty("updated", r.updated());
        o.add("value", r.raw());
        Path target = file(r.namespace(), r.key());
        Path temp = d.resolve(r.key() + ".json." + Long.toHexString(ThreadLocalRandom.current().nextLong()) + ".tmp");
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

    private static void remove(Path f) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                Files.deleteIfExists(f);
                return;
            } catch (FileSystemException e) {
                if (attempt >= 40) throw e;
                pause();
            }
        }
    }

    /** Runs {@code work} holding the namespace's lock file (another server's change waits, and so does this one). */
    private <T> T locked(String ns, Work<T> work) throws IOException {
        Path d = dir(ns);
        Files.createDirectories(d);
        Path lockFile = d.resolve(LOCK);
        ReentrantLock local = IN_PROCESS.computeIfAbsent(lockFile, p -> new ReentrantLock());
        try {
            if (!local.tryLock(LOCK_WAIT_MS, TimeUnit.MILLISECONDS)) throw new IOException("the namespace " + ns + " stayed locked for " + LOCK_WAIT_MS / 1000 + " s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for the lock of " + ns);
        }
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock lock = null;
            long until = System.currentTimeMillis() + LOCK_WAIT_MS;
            while (lock == null) {
                try {
                    lock = channel.tryLock();
                } catch (OverlappingFileLockException e) {
                    lock = null;   // cannot happen behind the process lock; wait as for another server
                }
                if (lock != null) break;
                if (System.currentTimeMillis() > until) throw new IOException("the namespace " + ns + " stayed locked by another server for " + LOCK_WAIT_MS / 1000 + " s");
                pause();
            }
            try {
                return work.run();
            } finally {
                lock.release();
            }
        } finally {
            local.unlock();
        }
    }

    private static void pause() throws IOException {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    static String message(Throwable e) {
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }
}
