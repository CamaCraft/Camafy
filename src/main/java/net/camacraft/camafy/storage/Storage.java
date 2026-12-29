package net.camacraft.camafy.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.servers.ServerNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

/**
 * Shared storage (0.1.98): the one place mods keep records about players and the network that every server of a network
 * must see the same way (balances, unlocks, statistics, settings). A record is a JSON object under a namespace and a key
 * ({@code gamestart.unlocks} / a player's UUID) with a version; where it is kept is the server owner's choice
 * ({@code [storage] mode}: {@link StorageMode}), never the mod's.
 *
 * <pre>{@code
 * static final StorageNamespace UNLOCKS = Storage.namespace("gamestart.unlocks");   // once, at mod construction
 *
 * UNLOCKS.update(player.getUUID(), v -> {
 *     JsonObject next = v == null ? new JsonObject() : v;   // null: no record yet
 *     next.addProperty("feather_fall", next.has("feather_fall") ? next.get("feather_fall").getAsInt() + 1 : 1);
 *     return next;
 * }).thenAccept(r -> server.execute(() -> { if (r.ok()) tell(player, "bought"); else tell(player, r.message()); }));
 *
 * Storage.add("camafy.economy", uuid, "balance", -250, 0)       // money: never below the floor, one step on the store
 * }</pre>
 *
 * <ul>
 * <li>Every call is asynchronous and nothing in it waits on the server thread; its future always completes with a
 *     {@link StorageResult} (never exceptionally) and may complete on any thread: go back to the server thread
 *     ({@code server.execute}) before touching the world. Don't wait for one answer inside another's callback: the two
 *     may need the same thread.</li>
 * <li>{@link #put} is compare-and-set: it names the version it read ({@link #ANY_VERSION} for none, 0 for "only while
 *     there is no record") and is refused ({@link StorageResult.Status#CONFLICT}) when another server changed the record
 *     since. {@link #update} reads, changes and puts, trying again on a conflict. {@link #add} and {@link #transfer}
 *     change a number in one step on the store and never take it below a floor.</li>
 * <li>Calls for one record are carried out in the order they were made ({@link #transfer} counts for the payer's), and
 *     its changes are heard in that order. Between the two steps of an {@link #update} another call may come in; it then
 *     tries again. Calls for different records have no order.</li>
 * <li>{@link #cached} is the last record a read, a change or a notice from another server brought, for what is shown;
 *     decide from a fresh read. {@link #listen} hears changes, made here or on other servers, on the server thread.</li>
 * <li>A namespace is registered by the mod that owns it ({@link #namespace}); calls for others are refused.</li>
 * </ul>
 * Switch: {@code [storage] enabled}, or {@code -Dcamafy.storage=false} (every call answers
 * {@link StorageResult.Status#DISABLED}).
 *
 * @since 0.1.98
 */
public final class Storage {
    /** {@link #put} or {@link #delete} without a version check. */
    public static final long ANY_VERSION = -1;
    /** {@link #add} or {@link #transfer} with no floor. */
    public static final long NO_FLOOR = Long.MIN_VALUE;
    /** Camafy's own namespace for {@code /camafy storage test}. */
    public static final String TEST_NAMESPACE = "camafy.storage.test";

    private static final AtomicInteger THREADS = new AtomicInteger();
    /** Where answers are worked on after the store gave them (never the server thread, never a link's reader). */
    static final ExecutorService EXEC = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Camafy storage #" + THREADS.incrementAndGet());
        t.setDaemon(true);
        return t;
    });
    static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Camafy storage timer");
        t.setDaemon(true);
        return t;
    });

    private static final Map<String, StorageNamespace> NAMESPACES = new ConcurrentHashMap<>();
    private static final Map<String, List<StorageListener>> LISTENERS = new ConcurrentHashMap<>();
    private static final Cache CACHE = new Cache();
    /** Records a notice may carry whole; larger ones are read again by whoever has them cached. */
    private static final int NOTICE_VALUE_BYTES = 8192;

    private static volatile StorageBackend backend;
    private static volatile String backendKey = "";
    private static volatile boolean warnedHubNetwork;
    private static boolean linked;
    private static int declared = -1;
    private static int ticks;

    private Storage() {}

    // ------------------------------------------------------------------ namespaces

    /**
     * Registers {@code name} (dotted lower-case words: {@code gamestart.unlocks}) for the calling mod and returns its
     * handle; registering it again returns the same one. Call it at mod construction or setup.
     *
     * @throws IllegalArgumentException when the name can't be a namespace
     */
    public static StorageNamespace namespace(String name) {
        String ns = StorageNames.namespace(name);
        if (ns == null) throw new IllegalArgumentException(StorageNames.whyNotNamespace(String.valueOf(name)));
        return NAMESPACES.computeIfAbsent(ns, StorageNamespace::new);
    }

    /** Whether a mod on this server registered {@code name}. */
    public static boolean registered(String name) {
        String ns = StorageNames.namespace(name);
        return ns != null && NAMESPACES.containsKey(ns);
    }

    /** The namespaces this server's mods registered, sorted. */
    public static Set<String> namespaces() {
        return new TreeSet<>(NAMESPACES.keySet());
    }

    // ------------------------------------------------------------------ the mode and the backend

    /** The layer's switch ({@code [storage] enabled}, {@code -Dcamafy.storage}). */
    public static boolean enabled() {
        return StorageConfig.enabled();
    }

    /** The mode in use: {@link StorageMode#AUTO} resolved, never AUTO itself. */
    public static StorageMode mode() {
        StorageMode m = StorageConfig.mode();
        ServerNetwork.Role role = ServerNetwork.role();
        if (m == StorageMode.AUTO) return role == ServerNetwork.Role.MEMBER && ServerNetwork.requestsSupported() ? StorageMode.NETWORK : StorageMode.LOCAL;
        if (m == StorageMode.NETWORK && role == ServerNetwork.Role.HUB) {
            if (!warnedHubNetwork) {
                warnedHubNetwork = true;
                Camafy.LOGGER.warn("[Camafy] [storage] mode is network on the hub, which has no hub to ask: it keeps the records itself (local); set local or database");
            }
            return StorageMode.LOCAL;
        }
        return m;
    }

    /** Why the mode is what it is, for {@code /camafy storage status}. */
    static String modeReason() {
        StorageMode configured = StorageConfig.mode();
        StorageMode m = mode();
        ServerNetwork.Role role = ServerNetwork.role();
        if (configured == StorageMode.AUTO) {
            if (m == StorageMode.NETWORK) return "auto: this server is a member of a server network, so the hub keeps the records";
            if (role == ServerNetwork.Role.HUB) return "auto: this server is the network's hub and keeps the records itself";
            if (role == ServerNetwork.Role.MEMBER) return "auto: this server is in a network whose mod carries no requests (CamaCraft Networking 0.1.4 or later shares storage), so it keeps its own";
            return "auto: this server isn't in a server network";
        }
        if (configured != m) return configured.id() + " in the config, " + m.id() + " here (the hub keeps the records itself)";
        return "set in the config";
    }

    /** The backend of the mode in use, made (or made again after a config change) when needed; null when there is none (no server running). */
    @Nullable
    static StorageBackend backend() {
        if (!enabled()) return null;
        StorageMode m = mode();
        String key;
        Path folder = null;
        DatabaseBackend.Settings db = null;
        switch (m) {
            case DATABASE -> {
                db = StorageConfig.database();
                key = "database:" + db.identity();
            }
            case NETWORK -> key = "network";
            default -> {
                folder = localFolder();
                if (folder == null) return null;
                key = "local:" + folder;
            }
        }
        StorageBackend b = backend;
        if (b != null && key.equals(backendKey)) return b;
        synchronized (Storage.class) {
            if (backend != null && key.equals(backendKey)) return backend;
            StorageBackend old = backend;
            StorageBackend made = switch (m) {
                case DATABASE -> new DatabaseBackend(db);
                case NETWORK -> new NetworkBackend();
                default -> new LocalBackend(folder, StorageConfig.folderPath() != null);
            };
            backend = made;
            backendKey = key;
            CACHE.clear();
            declared = -1;
            if (old != null) EXEC.execute(old::close);
            Camafy.LOGGER.info("[Camafy] Shared storage: {} mode, {}", m.id(), made.describe());
            return made;
        }
    }

    /** The backend that keeps records itself (not the hub's link): what the hub answers members from. */
    @Nullable
    static StorageBackend keeper() {
        StorageBackend b = backend();
        return b == null || b instanceof NetworkBackend ? null : b;
    }

    /** The local mode's folder: {@code [storage] folder}, else the running server's world (for tools and tests). */
    @Nullable
    public static Path localFolder() {
        Path configured = StorageConfig.folderPath();
        if (configured != null) return configured;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getWorldPath(LevelResource.ROOT).resolve("camafy").resolve("storage").toAbsolutePath().normalize();
    }

    /** What the records are kept in, for people. */
    public static String describe() {
        if (!enabled()) return "switched off ([storage] enabled)";
        StorageBackend b = backend();
        return b == null ? "nothing yet (no server is running)" : b.describe();
    }

    // ------------------------------------------------------------------ checks

    private record Checked(String ns, String key, @Nullable StorageResult refusal) {
    }

    private static Checked check(String namespace, String key, boolean registeredOnly) {
        if (!enabled()) return new Checked("", "", StorageResult.of(StorageResult.Status.DISABLED, String.valueOf(namespace), String.valueOf(key), "the shared storage is switched off ([storage] enabled)"));
        String ns = StorageNames.namespace(namespace);
        if (ns == null) return new Checked("", "", StorageResult.of(StorageResult.Status.REFUSED, String.valueOf(namespace), String.valueOf(key), StorageNames.whyNotNamespace(String.valueOf(namespace))));
        if (registeredOnly && !NAMESPACES.containsKey(ns)) return new Checked(ns, "", StorageResult.of(StorageResult.Status.REFUSED, ns, String.valueOf(key), "the namespace " + ns + " isn't registered (Storage.namespace)"));
        String k = StorageNames.key(key);
        if (k == null) return new Checked(ns, "", StorageResult.of(StorageResult.Status.REFUSED, ns, String.valueOf(key), StorageNames.whyNotKey(String.valueOf(key))));
        return new Checked(ns, k, null);
    }

    @Nullable
    private static String tooLarge(@Nullable JsonObject value) {
        if (value == null) return null;
        int size = Mutations.size(value);
        return size > StorageConfig.maxRecordBytes() ? "the record would be " + size / 1024 + " KB, above [storage] maxRecordKilobytes (" + StorageConfig.maxRecordBytes() / 1024 + ")" : null;
    }

    @Nullable
    private static String badField(String field) {
        return field == null || field.isEmpty() || field.length() > 64 ? "a field name of 1 to 64 characters is needed" : null;
    }

    private static CompletableFuture<StorageResult> done(StorageResult r) {
        return CompletableFuture.completedFuture(r);
    }

    private static StorageResult noBackend(String ns, String key) {
        return StorageResult.of(StorageResult.Status.UNAVAILABLE, ns, key, "no server is running, so there is no world to keep records in");
    }

    // ------------------------------------------------------------------ calls

    /** The record (absent when there is none). Refreshes the cache. */
    public static CompletableFuture<StorageResult> get(String namespace, String key) {
        Checked c = check(namespace, key, true);
        if (c.refusal() != null) return done(c.refusal());
        StorageBackend b = backend();
        if (b == null) return done(noBackend(c.ns(), c.key()));
        return b.get(c.ns(), c.key()).thenApply(Storage::read);
    }

    /**
     * Writes the record when its version is still {@code expectedVersion}: the version it was read at, 0 for "only while
     * there is no record", {@link #ANY_VERSION} for no check. Refused ({@link StorageResult.Status#CONFLICT}, with the
     * record as it is now) when another change came first.
     */
    public static CompletableFuture<StorageResult> put(String namespace, String key, JsonObject value, long expectedVersion) {
        Checked c = check(namespace, key, true);
        if (c.refusal() != null) return done(c.refusal());
        if (value == null) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), "no value (delete removes a record)"));
        String big = tooLarge(value);
        if (big != null) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), big));
        if (expectedVersion < ANY_VERSION) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), "a version can't be below -1"));
        StorageBackend b = backend();
        if (b == null) return done(noBackend(c.ns(), c.key()));
        return b.put(c.ns(), c.key(), value, expectedVersion, 0, 0).thenApply(r -> settle(r, b, thisServer()));
    }

    /**
     * Reads the record, hands {@code change} a copy of its value (null when there is none) and puts what it returns
     * against the version read; when another server changed the record meanwhile it reads again and tries again
     * ({@code [storage] updateRetries}). {@code change} returning null leaves the record as it is (the answer is then the
     * record read). {@code change} may run several times, on a storage thread: it must only work out the new value.
     */
    public static CompletableFuture<StorageResult> update(String namespace, String key, UnaryOperator<JsonObject> change) {
        Checked c = check(namespace, key, true);
        if (c.refusal() != null) return done(c.refusal());
        if (change == null) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), "no change"));
        return attempt(c.ns(), c.key(), change, 0);
    }

    private static CompletableFuture<StorageResult> attempt(String ns, String key, UnaryOperator<JsonObject> change, int tries) {
        return get(ns, key).thenComposeAsync(r -> {
            if (!r.ok()) return done(r);
            JsonObject next;
            try {
                next = change.apply(r.record().exists() ? r.record().value() : null);
            } catch (RuntimeException e) {
                return done(new StorageResult(StorageResult.Status.REFUSED, r.record(), "the change failed: " + e, null));
            }
            if (next == null) return done(r);
            return put(ns, key, next, r.record().version()).thenCompose(p -> {
                if (p.status() != StorageResult.Status.CONFLICT || tries + 1 >= StorageConfig.updateRetries()) return done(p);
                // another server came first: a short, growing, random wait, then the whole read-change-write again
                CompletableFuture<StorageResult> later = new CompletableFuture<>();
                long wait = 5 + ThreadLocalRandom.current().nextLong(10L << Math.min(tries, 5));
                TIMER.schedule(() -> attempt(ns, key, change, tries + 1).whenComplete((v, e) -> {
                    if (e != null) later.complete(StorageResult.of(StorageResult.Status.FAILED, ns, key, String.valueOf(e)));
                    else later.complete(v);
                }), wait, TimeUnit.MILLISECONDS);
                return later;
            });
        }, EXEC);
    }

    /** Deletes the record when its version is {@code expectedVersion} (or always, {@link #ANY_VERSION}). Deleting nothing is OK. */
    public static CompletableFuture<StorageResult> delete(String namespace, String key, long expectedVersion) {
        Checked c = check(namespace, key, true);
        if (c.refusal() != null) return done(c.refusal());
        StorageBackend b = backend();
        if (b == null) return done(noBackend(c.ns(), c.key()));
        return b.delete(c.ns(), c.key(), expectedVersion).thenApply(r -> settle(r, b, thisServer()));
    }

    /**
     * Adds {@code delta} (below zero to take) to the whole number {@code field} in one step on the store; a missing record
     * or field counts as 0. Refused ({@link StorageResult.Status#BELOW_FLOOR}, the record as it is) when the number would
     * end below {@code floor} ({@link #NO_FLOOR} for none). The answer's record holds the new number.
     */
    public static CompletableFuture<StorageResult> add(String namespace, String key, String field, long delta, long floor) {
        return add(namespace, key, field, delta, floor, null);
    }

    /** {@link #add(String, String, String, long, long)} that also sets the fields of {@code alsoSet} in the same step. */
    public static CompletableFuture<StorageResult> add(String namespace, String key, String field, long delta, long floor, @Nullable JsonObject alsoSet) {
        Checked c = check(namespace, key, true);
        if (c.refusal() != null) return done(c.refusal());
        String bad = badField(field);
        if (bad == null) bad = tooLarge(alsoSet);
        if (bad != null) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), bad));
        StorageBackend b = backend();
        if (b == null) return done(noBackend(c.ns(), c.key()));
        return b.add(c.ns(), c.key(), field, delta, floor, alsoSet).thenApply(r -> settle(r, b, thisServer()));
    }

    /**
     * Moves {@code amount} (above zero) of {@code field} from one record to another of the same namespace in one step:
     * both change or neither does. Refused ({@link StorageResult.Status#BELOW_FLOOR}) when the payer's number would end
     * below {@code floor}. The answer's record is the payer's, {@link StorageResult#other()} the payee's.
     */
    public static CompletableFuture<StorageResult> transfer(String namespace, String fromKey, String toKey, String field, long amount, long floor) {
        return transfer(namespace, fromKey, toKey, field, amount, floor, null, null);
    }

    /** {@link #transfer(String, String, String, String, long, long)} that also sets fields in each record. */
    public static CompletableFuture<StorageResult> transfer(String namespace, String fromKey, String toKey, String field, long amount, long floor,
                                                            @Nullable JsonObject alsoSetFrom, @Nullable JsonObject alsoSetTo) {
        Checked c = check(namespace, fromKey, true);
        if (c.refusal() != null) return done(c.refusal());
        String to = StorageNames.key(toKey);
        if (to == null) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), StorageNames.whyNotKey(String.valueOf(toKey))));
        String bad = badField(field);
        if (bad == null && amount <= 0) bad = "the amount must be above zero";
        if (bad == null && to.equals(c.key())) bad = "a transfer needs two different records";
        if (bad == null) bad = tooLarge(alsoSetFrom);
        if (bad == null) bad = tooLarge(alsoSetTo);
        if (bad != null) return done(StorageResult.of(StorageResult.Status.REFUSED, c.ns(), c.key(), bad));
        StorageBackend b = backend();
        if (b == null) return done(noBackend(c.ns(), c.key()));
        return b.transfer(c.ns(), c.key(), to, field, amount, floor, alsoSetFrom, alsoSetTo).thenApply(r -> settle(r, b, thisServer()));
    }

    /** Every key of a namespace, in order (all pages). For leaderboards and staff; a large namespace takes a while. */
    public static CompletableFuture<StorageKeys> list(String namespace) {
        Checked c = check(namespace, "x", true);
        if (c.refusal() != null) return CompletableFuture.completedFuture(StorageKeys.failed(c.refusal().status(), c.refusal().message()));
        StorageBackend b = backend();
        if (b == null) return CompletableFuture.completedFuture(StorageKeys.failed(StorageResult.Status.UNAVAILABLE, "no server is running"));
        return gather(b, c.ns(), "", new ArrayList<>());
    }

    /** One page of keys after {@code after} ("" for the first), at most {@code limit} (up to 2000). */
    public static CompletableFuture<StorageKeys> list(String namespace, String after, int limit) {
        Checked c = check(namespace, "x", true);
        if (c.refusal() != null) return CompletableFuture.completedFuture(StorageKeys.failed(c.refusal().status(), c.refusal().message()));
        StorageBackend b = backend();
        if (b == null) return CompletableFuture.completedFuture(StorageKeys.failed(StorageResult.Status.UNAVAILABLE, "no server is running"));
        return b.list(c.ns(), after == null ? "" : after.toLowerCase(java.util.Locale.ROOT), Math.max(1, Math.min(limit, NetworkBackend.PAGE)));
    }

    static CompletableFuture<StorageKeys> gather(StorageBackend b, String ns, String after, List<String> into) {
        return b.list(ns, after, NetworkBackend.PAGE).thenCompose(k -> {
            if (!k.ok()) return CompletableFuture.completedFuture(k);
            into.addAll(k.keys());
            if (k.more() && !k.keys().isEmpty()) return gather(b, ns, k.keys().get(k.keys().size() - 1), into);
            return CompletableFuture.completedFuture(StorageKeys.ok(into, false));
        });
    }

    /** What the backend in use says of itself (for a member: the hub's backend). */
    public static CompletableFuture<StorageInfo> info() {
        if (!enabled()) return CompletableFuture.completedFuture(StorageInfo.failed(StorageResult.Status.DISABLED, "", "the shared storage is switched off"));
        StorageBackend b = backend();
        if (b == null) return CompletableFuture.completedFuture(StorageInfo.failed(StorageResult.Status.UNAVAILABLE, "", "no server is running"));
        return b.info();
    }

    // UUID keys, the common case
    public static CompletableFuture<StorageResult> get(String namespace, UUID key) {
        return get(namespace, String.valueOf(key));
    }

    public static CompletableFuture<StorageResult> put(String namespace, UUID key, JsonObject value, long expectedVersion) {
        return put(namespace, String.valueOf(key), value, expectedVersion);
    }

    public static CompletableFuture<StorageResult> update(String namespace, UUID key, UnaryOperator<JsonObject> change) {
        return update(namespace, String.valueOf(key), change);
    }

    public static CompletableFuture<StorageResult> add(String namespace, UUID key, String field, long delta, long floor) {
        return add(namespace, String.valueOf(key), field, delta, floor, null);
    }

    // ------------------------------------------------------------------ the cache and listeners

    /**
     * The last record seen for this namespace and key (by a read, a change, or another server's change the hub told of),
     * or empty when none was seen. The record may be absent ({@link StoredRecord#exists()} false: known not to exist).
     * For what is shown; read before deciding.
     */
    public static Optional<StoredRecord> cached(String namespace, String key) {
        String ns = StorageNames.namespace(namespace), k = StorageNames.key(key);
        if (ns == null || k == null) return Optional.empty();
        return Optional.ofNullable(CACHE.get(ns, k));
    }

    public static Optional<StoredRecord> cached(String namespace, UUID key) {
        return cached(namespace, String.valueOf(key));
    }

    /** Forgets what is cached for this record, so the next {@link #cached} is empty until a read. */
    public static void forget(String namespace, String key) {
        String ns = StorageNames.namespace(namespace), k = StorageNames.key(key);
        if (ns != null && k != null) CACHE.remove(ns, k);
    }

    /**
     * Hears every change of a record in {@code namespace}, on the server thread: changes made on this server, and in a
     * network those made on any other (the hub tells every server, so a member's balance shown on another follows at
     * once). A change another server made to a record this server never read comes with the record as it is now.
     */
    public static void listen(String namespace, StorageListener listener) {
        String ns = StorageNames.namespace(namespace);
        if (ns == null) throw new IllegalArgumentException(StorageNames.whyNotNamespace(String.valueOf(namespace)));
        if (listener != null) LISTENERS.computeIfAbsent(ns, n -> new CopyOnWriteArrayList<>()).add(listener);
    }

    /** A read's answer, into the cache. */
    private static StorageResult read(StorageResult r) {
        if (r.ok()) CACHE.offer(r.record());
        return r;
    }

    /** A change's answer: into the cache, to listeners and, from a store others share, to the other servers. */
    static StorageResult settle(StorageResult r, StorageBackend b, String by) {
        if (r.ok()) {
            boolean here = by.equals(thisServer());
            for (StoredRecord rec : r.other() == null ? List.of(r.record()) : List.of(r.record(), r.other())) {
                CACHE.offer(rec);
                changed(rec, by, here);
                if (announces(b)) announce(rec, by);
            }
        } else if (r.status() == StorageResult.Status.CONFLICT || r.status() == StorageResult.Status.BELOW_FLOOR) {
            CACHE.offer(r.record());   // the store's own answer: as fresh as a read
        }
        return r;
    }

    private static String thisServer() {
        return ServerNetwork.thisServer();
    }

    private static void changed(StoredRecord r, String by, boolean here) {
        List<StorageListener> listeners = LISTENERS.get(r.namespace());
        if (listeners == null || listeners.isEmpty()) return;
        StorageChange change = new StorageChange(r.namespace(), r.key(), r, by, here);
        Runnable tell = () -> {
            for (StorageListener l : listeners) {
                try {
                    l.changed(change);
                } catch (RuntimeException e) {
                    Camafy.LOGGER.warn("[Camafy] A storage listener of {} failed: {}", r.namespace(), e.toString());
                }
            }
        };
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && !server.isSameThread()) server.execute(tell);
        else tell.run();
    }

    // ------------------------------------------------------------------ notices between servers

    /** Whether this server's changes are news for others: it keeps records others use (the hub, a shared store). */
    private static boolean announces(StorageBackend b) {
        if (b instanceof NetworkBackend || !ServerNetwork.requestsSupported() || !ServerNetwork.connected()) return false;
        return b.shared() || ServerNetwork.role() == ServerNetwork.Role.HUB;
    }

    private static void announce(StoredRecord r, String by) {
        JsonObject o = new JsonObject();
        o.addProperty("ns", r.namespace());
        o.addProperty("key", r.key());
        o.addProperty("by", by);
        o.addProperty("version", r.version());
        o.addProperty("deleted", !r.exists());
        if (r.exists() && Mutations.size(r.raw()) <= NOTICE_VALUE_BYTES) o.add("record", StorageWire.record(r));
        ServerNetwork.notice(StorageWire.TOPIC, o);
    }

    private static final java.util.concurrent.atomic.AtomicLong NOTICES = new java.util.concurrent.atomic.AtomicLong();
    private static volatile String lastNotice = "";
    private static volatile long lastNoticeAt;

    /** Change notices heard from other servers since the start, and the last one, for {@code /camafy storage status}. */
    static String noticesHeard() {
        long n = NOTICES.get();
        if (n == 0) return "none yet";
        return n + " (the last: " + lastNotice + ", " + Math.max(0, (System.currentTimeMillis() - lastNoticeAt) / 1000) + " s ago)";
    }

    /** Another server changed a record (on the link's thread). */
    static void onNotice(String from, JsonObject body) {
        if (!enabled()) return;
        String ns = StorageNames.namespace(StorageWire.str(body, "ns")), key = StorageNames.key(StorageWire.str(body, "key"));
        if (ns == null || key == null) return;
        String by = StorageWire.str(body, "by");
        if (by.isEmpty()) by = from;
        NOTICES.incrementAndGet();
        lastNotice = ns + "/" + key + " from " + from + (by.equals(from) ? "" : " for " + by);
        lastNoticeAt = System.currentTimeMillis();
        boolean interested = CACHE.has(ns, key) || LISTENERS.containsKey(ns);
        if (!interested) return;
        StorageBackend b = backend();
        if (b == null) return;
        String origin = by;
        if (b instanceof NetworkBackend) {
            // a member takes what the hub says of the hub's records, and only that
            if (!from.equals(ServerNetwork.hubServer())) return;
            boolean mine = origin.equals(thisServer());
            JsonElement deleted = body.get("deleted");
            StoredRecord rec = deleted != null && deleted.isJsonPrimitive() && deleted.getAsBoolean() ? StoredRecord.absent(ns, key) : StorageWire.record(body.get("record"));
            if (rec != null && rec.namespace().equals(ns) && rec.key().equals(key)) {
                if (CACHE.offer(rec) && !mine) changed(rec, origin, false);
            } else {
                b.get(ns, key).thenAccept(r -> {
                    if (r.ok() && CACHE.offer(r.record()) && !mine) changed(r.record(), origin, false);
                });
            }
        } else if (b.shared()) {
            // another server changed a store this one may share: read it again here
            StoredRecord before = CACHE.get(ns, key);
            b.get(ns, key).thenAccept(r -> {
                if (!r.ok()) return;
                CACHE.offer(r.record());
                if (before == null || before.version() != r.record().version() || before.exists() != r.record().exists()) changed(r.record(), origin, false);
            });
        }
    }

    // ------------------------------------------------------------------ wiring

    /** Called once from Camafy's constructor. */
    public static void init(IEventBus forge) {
        namespace(TEST_NAMESPACE);
        ServerNetwork.serve(StorageWire.TOPIC, StorageServe::handle);
        ServerNetwork.onNotice(StorageWire.TOPIC, Storage::onNotice);
        forge.addListener((ServerAboutToStartEvent e) -> {
            linked = false;
            declared = -1;
        });
        forge.addListener((ServerStartedEvent e) -> {
            if (!enabled()) {
                Camafy.LOGGER.info("[Camafy] Shared storage is switched off");
                return;
            }
            backend();   // made now, with its line in the log
            Camafy.LOGGER.info("[Camafy] Shared storage mode: {} ({})", mode().id(), modeReason());
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && ++ticks % 20 == 0) tick();
        });
        forge.addListener((ServerStoppedEvent e) -> stopped());
        StorageCommand.init(forge);
    }

    /** Once a second: a member's link coming up (namespaces told to the hub, cached records read again). */
    private static void tick() {
        if (!enabled()) return;
        StorageBackend b = backend;
        boolean up = b instanceof NetworkBackend && ServerNetwork.connected();
        if (up && !linked) {
            linked = true;
            declared = -1;
            refreshCached((NetworkBackend) b);
        }
        if (!up) linked = false;
        if (linked && NAMESPACES.size() != declared) {
            int count = NAMESPACES.size();
            ((NetworkBackend) b).declare(namespaces()).thenAccept(ok -> {
                if (ok) declared = count;
            });
            declared = count;   // asked; asked again after a failure only when the link comes back
        }
    }

    /** After the link was away, the hub's changes meanwhile were missed: what is cached is read again (the latest few hundred). */
    private static void refreshCached(NetworkBackend b) {
        List<StoredRecord> recent = CACHE.recent(256);
        CACHE.clear();
        for (StoredRecord before : recent) {
            b.get(before.namespace(), before.key()).thenAccept(r -> {
                if (!r.ok()) return;
                CACHE.offer(r.record());
                if (before.version() != r.record().version() || before.exists() != r.record().exists()) changed(r.record(), "", false);
            });
        }
    }

    private static void stopped() {
        StorageBackend b;
        synchronized (Storage.class) {
            b = backend;
            backend = null;
            backendKey = "";
        }
        CACHE.clear();
        linked = false;
        if (b != null) b.close();
    }

    // ------------------------------------------------------------------ the cache

    /** The latest records, by namespace and key, least recently used dropped first. */
    static final class Cache {
        private final LinkedHashMap<String, StoredRecord> map = new LinkedHashMap<>(256, 0.75f, true);

        private static String id(String ns, String key) {
            return ns + '/' + key;
        }

        /** Keeps {@code r} unless an older version of a record that still exists; true when kept. */
        synchronized boolean offer(StoredRecord r) {
            int max = StorageConfig.cacheEntries();
            if (max <= 0) {
                map.clear();
                return true;
            }
            String id = id(r.namespace(), r.key());
            StoredRecord old = map.get(id);
            if (old != null && old.exists() && r.exists() && r.version() < old.version()) return false;
            map.put(id, r);
            Iterator<String> it = map.keySet().iterator();
            while (map.size() > max && it.hasNext()) {
                it.next();
                it.remove();
            }
            return true;
        }

        @Nullable
        synchronized StoredRecord get(String ns, String key) {
            return map.get(id(ns, key));
        }

        synchronized boolean has(String ns, String key) {
            return map.containsKey(id(ns, key));
        }

        synchronized void remove(String ns, String key) {
            map.remove(id(ns, key));
        }

        synchronized void clear() {
            map.clear();
        }

        synchronized int size() {
            return map.size();
        }

        /** The {@code n} most recently used records. */
        synchronized List<StoredRecord> recent(int n) {
            List<StoredRecord> all = new ArrayList<>(map.values());
            return all.subList(Math.max(0, all.size() - n), all.size());
        }
    }

    static int cachedCount() {
        return CACHE.size();
    }

    /** For the gametests: the cache emptied. */
    public static void clearCache() {
        CACHE.clear();
    }
}
