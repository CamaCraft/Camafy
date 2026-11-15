package net.camacraft.camafy.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.servers.ServerNetwork;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * {@code /camafy storage migrate} (0.1.98): copies every record from one store to another, or a plain folder of JSON
 * files into one namespace. A record the target lacks is copied with its version and time; one the target holds older is
 * replaced; one the target holds as new or newer is kept, unless {@code --overwrite}. Nothing is deleted from either side.
 * <pre>
 * migrate &lt;from&gt; &lt;to&gt; [--namespace &lt;ns&gt;] [--overwrite] [--dry-run]
 * migrate --from-folder &lt;path&gt; --namespace &lt;ns&gt; [--to &lt;store&gt;] [--overwrite] [--dry-run]
 * </pre>
 * A store is {@code current} (the one in use), {@code local} (the configured folder, or the world's), {@code local:<path>}
 * (a storage folder anywhere), {@code database} ({@code [storage.database]}) or {@code network} (the hub, from a member).
 * One migration at a time, on a thread of its own.
 */
final class StorageMigration {
    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static final long WAIT_S = 60;
    private static final int PAGE = 500;

    private StorageMigration() {}

    record Options(String from, String to, @Nullable Path folder, @Nullable String namespace, boolean overwrite, boolean dryRun) {
    }

    record Report(long copied, long replaced, long kept, long skipped, long failed, long millis, List<String> problems) {
        String line() {
            return copied + " copied, " + replaced + " replaced (older in the target), " + kept + " kept (the target's as new or newer, or the same), "
                    + skipped + " skipped (not records), " + failed + " failed, in " + (millis < 10_000 ? millis + " ms" : millis / 1000 + " s");
        }
    }

    // ------------------------------------------------------------------ parsing

    static Options parse(String text) {
        List<String> words = words(text == null ? "" : text);
        List<String> plain = new ArrayList<>();
        String folder = null, namespace = null, to = null;
        boolean overwrite = false, dry = false;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i);
            switch (w) {
                case "--from-folder" -> folder = value(words, ++i, w);
                case "--namespace" -> namespace = value(words, ++i, w);
                case "--to" -> to = value(words, ++i, w);
                case "--overwrite" -> overwrite = true;
                case "--dry-run" -> dry = true;
                default -> {
                    if (w.startsWith("--")) throw new IllegalArgumentException("unknown option " + w);
                    plain.add(w);
                }
            }
        }
        String ns = null;
        if (namespace != null) {
            ns = StorageNames.namespace(namespace);
            if (ns == null) throw new IllegalArgumentException(StorageNames.whyNotNamespace(namespace));
        }
        if (folder != null) {
            if (ns == null) throw new IllegalArgumentException("--from-folder needs --namespace <ns>: the namespace the files go into");
            if (plain.size() > 1 || (to != null && !plain.isEmpty())) throw new IllegalArgumentException("--from-folder takes one target: --to <store>");
            Path p;
            try {
                p = Path.of(folder);
                if (!p.isAbsolute()) p = FMLPaths.GAMEDIR.get().resolve(p).normalize();
            } catch (InvalidPathException e) {
                throw new IllegalArgumentException("'" + folder + "' isn't a path");
            }
            return new Options("folder", to != null ? to : plain.isEmpty() ? "current" : plain.get(0), p, ns, overwrite, dry);
        }
        if (plain.size() != 2 || to != null) throw new IllegalArgumentException("name two stores: migrate <from> <to> (current, local, local:<path>, database, network)");
        return new Options(plain.get(0), plain.get(1), null, ns, overwrite, dry);
    }

    private static String value(List<String> words, int i, String option) {
        if (i >= words.size()) throw new IllegalArgumentException(option + " needs a value");
        return words.get(i);
    }

    /** Words split at spaces, a "quoted part" kept whole (a path with spaces). */
    private static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder w = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                any = true;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (any) out.add(w.toString());
                w.setLength(0);
                any = false;
            } else {
                w.append(c);
                any = true;
            }
        }
        if (quoted) throw new IllegalArgumentException("a quote isn't closed");
        if (any) out.add(w.toString());
        return out;
    }

    // ------------------------------------------------------------------ stores

    /** A store and whether the migration made it (and so closes it). */
    private record Store(StorageBackend backend, boolean temporary) {
    }

    private static Store store(String spec) {
        StorageBackend current = Storage.backend();
        String s = spec.trim();
        String lower = s.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("current")) {
            if (current == null) throw new IllegalArgumentException("there is no store in use (is the storage switched off?)");
            return new Store(current, false);
        }
        if (lower.equals("local") || lower.startsWith("local:")) {
            Path p;
            if (lower.equals("local")) {
                p = Storage.localFolder();
                if (p == null) throw new IllegalArgumentException("no local folder: no server is running and [storage] folder is empty");
            } else {
                try {
                    p = Path.of(s.substring(6));
                    if (!p.isAbsolute()) p = FMLPaths.GAMEDIR.get().resolve(p);
                    p = p.toAbsolutePath().normalize();
                } catch (InvalidPathException e) {
                    throw new IllegalArgumentException("'" + s.substring(6) + "' isn't a path");
                }
            }
            if (current instanceof LocalBackend l && l.root().equals(p.toAbsolutePath().normalize())) return new Store(current, false);
            return new Store(new LocalBackend(p, true), true);
        }
        if (lower.equals("database")) {
            DatabaseBackend.Settings settings = StorageConfig.database();
            if (current instanceof DatabaseBackend d && d.settings().identity().equals(settings.identity())) return new Store(current, false);
            return new Store(new DatabaseBackend(settings), true);
        }
        if (lower.equals("network")) {
            if (current instanceof NetworkBackend) return new Store(current, false);
            if (ServerNetwork.role() != ServerNetwork.Role.MEMBER || !ServerNetwork.requestsSupported()) {
                throw new IllegalArgumentException("network is the hub's store, seen from a member: this server isn't a member of a network");
            }
            return new Store(new NetworkBackend(), true);
        }
        throw new IllegalArgumentException("'" + spec + "' isn't a store (current, local, local:<path>, database, network)");
    }

    // ------------------------------------------------------------------ running

    /** Starts a migration on its own thread; the future completes with its report (or fails with why it couldn't run). */
    static CompletableFuture<Report> start(Options o, Consumer<String> progress) {
        if (!Storage.enabled()) return CompletableFuture.failedFuture(new IllegalStateException("the shared storage is switched off"));
        if (!RUNNING.compareAndSet(false, true)) return CompletableFuture.failedFuture(new IllegalStateException("a migration is running already"));
        CompletableFuture<Report> out = new CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                out.complete(run(o, progress));
            } catch (Throwable e) {
                out.completeExceptionally(e);
            } finally {
                RUNNING.set(false);
            }
        }, "Camafy storage migration");
        t.setDaemon(true);
        t.start();
        return out;
    }

    private static Report run(Options o, Consumer<String> progress) throws Exception {
        long start = System.currentTimeMillis();
        Store target = store(o.to());
        Store source = o.folder() == null ? store(o.from()) : null;
        try {
            if (source != null && source.backend() == target.backend()) throw new IllegalArgumentException("the two stores are the same");
            if (source != null && source.backend().kind().equals(target.backend().kind()) && source.backend().describe().equals(target.backend().describe())) {
                throw new IllegalArgumentException("the two stores are the same (" + target.backend().describe() + ")");
            }
            Counter count = new Counter();
            progress.accept((o.dryRun() ? "Dry run (nothing is written): " : "Migrating ") + (o.folder() != null ? "the files in " + o.folder() + " into " + o.namespace()
                    : "from " + source.backend().describe()) + " to " + target.backend().describe() + (o.overwrite() ? ", overwriting newer records" : ""));
            if (o.folder() != null) {
                tellHub(List.of(o.namespace()), target);
                fromFolder(o, target.backend(), count, progress);
            } else {
                Collection<String> namespaces;
                if (o.namespace() != null) {
                    namespaces = List.of(o.namespace());
                } else {
                    StorageInfo info = source.backend().info().get(WAIT_S, TimeUnit.SECONDS);
                    if (!info.ok()) throw new IllegalStateException("the source can't list its namespaces: " + info.message());
                    namespaces = info.counts().keySet();
                }
                tellHub(namespaces, source, target);
                for (String ns : namespaces) fromStore(o, ns, source.backend(), target.backend(), count, progress);
            }
            return new Report(count.copied, count.replaced, count.kept, count.skipped, count.failed, System.currentTimeMillis() - start, count.problems);
        } finally {
            if (source != null && source.temporary()) source.backend().close();
            if (target.temporary()) target.backend().close();
        }
    }

    /** A hub answers a member only for namespaces it knows: tell it of these too. */
    private static void tellHub(Collection<String> namespaces, Store... stores) throws Exception {
        for (Store s : stores) {
            if (s.backend() instanceof NetworkBackend n) {
                Set<String> all = new TreeSet<>(Storage.namespaces());
                all.addAll(namespaces);
                if (!n.declare(all).get(WAIT_S, TimeUnit.SECONDS)) throw new IllegalStateException("the hub didn't take the namespaces to migrate");
            }
        }
    }

    private static final class Counter {
        long copied, replaced, kept, skipped, failed, seen;
        final List<String> problems = new ArrayList<>();

        void problem(String line) {
            failed++;
            if (problems.size() < 20) problems.add(line);
        }
    }

    private static void fromStore(Options o, String ns, StorageBackend source, StorageBackend target, Counter count, Consumer<String> progress) throws Exception {
        String after = "";
        while (true) {
            StorageKeys page = source.list(ns, after, PAGE).get(WAIT_S, TimeUnit.SECONDS);
            if (!page.ok()) {
                count.problem(ns + ": the source can't list it: " + page.message());
                return;
            }
            for (String key : page.keys()) {
                StorageResult r = source.get(ns, key).get(WAIT_S, TimeUnit.SECONDS);
                if (!r.ok()) count.problem(ns + "/" + key + ": " + r.message());
                else if (r.record().exists()) copy(o, r.record(), target, count, progress);
            }
            if (!page.more() || page.keys().isEmpty()) return;
            after = page.keys().get(page.keys().size() - 1);
        }
    }

    private static void fromFolder(Options o, StorageBackend target, Counter count, Consumer<String> progress) throws Exception {
        Path dir = o.folder();
        if (!Files.isDirectory(dir)) throw new IllegalArgumentException("no folder " + dir);
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        for (Path f : files) {
            String name = f.getFileName().toString();
            String key = StorageNames.key(name.substring(0, name.length() - 5));
            if (key == null) {
                count.skipped++;
                continue;
            }
            JsonObject value;
            long modified;
            try {
                JsonElement e = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
                if (!e.isJsonObject()) {
                    count.skipped++;
                    continue;
                }
                value = e.getAsJsonObject();
                modified = Files.getLastModifiedTime(f).toMillis();
            } catch (IOException | RuntimeException e) {
                count.problem(name + ": can't be read (" + e.getMessage() + ")");
                continue;
            }
            copy(o, StoredRecord.of(o.namespace(), key, value, 1, modified), target, count, progress);
        }
    }

    /** One record into the target, by the rules in the class comment. */
    private static void copy(Options o, StoredRecord src, StorageBackend target, Counter count, Consumer<String> progress) throws Exception {
        String id = src.namespace() + "/" + src.key();
        if (Mutations.size(src.raw()) > StorageConfig.maxRecordBytes()) {
            count.problem(id + ": larger than [storage] maxRecordKilobytes");
            return;
        }
        StorageResult t = target.get(src.namespace(), src.key()).get(WAIT_S, TimeUnit.SECONDS);
        if (!t.ok()) {
            count.problem(id + ": the target can't read it: " + t.message());
            return;
        }
        StoredRecord cur = t.record();
        boolean replace;
        if (!cur.exists()) {
            replace = false;
        } else if (cur.raw().equals(src.raw()) || (cur.updated() >= src.updated() && !o.overwrite())) {
            count.kept++;
            tick(count, progress);
            return;
        } else {
            replace = true;
        }
        if (!o.dryRun()) {
            long version = cur.exists() ? Math.max(src.version(), cur.version() + 1) : Math.max(1, src.version());
            StorageResult w = target.put(src.namespace(), src.key(), src.raw(), cur.exists() ? cur.version() : 0, version, src.updated() > 0 ? src.updated() : 0)
                    .get(WAIT_S, TimeUnit.SECONDS);
            if (target == Storage.backend()) Storage.settle(w, target, ServerNetwork.thisServer());
            if (!w.ok()) {
                count.problem(id + ": " + w.status() + (w.message().isEmpty() ? "" : " " + w.message()));
                return;
            }
        }
        if (replace) count.replaced++;
        else count.copied++;
        tick(count, progress);
    }

    private static void tick(Counter count, Consumer<String> progress) {
        if (++count.seen % 1000 == 0) progress.accept(count.seen + " records so far...");
    }

    /** Store names for suggestions. */
    static Set<String> stores() {
        Set<String> s = new LinkedHashSet<>(List.of("current", "local", "database"));
        if (ServerNetwork.role() == ServerNetwork.Role.MEMBER) s.add("network");
        return s;
    }

    static void log(String line) {
        Camafy.LOGGER.info("[Camafy] [storage migrate] {}", line);
    }
}
