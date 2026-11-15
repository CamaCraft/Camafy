package net.camacraft.camafy.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.camacraft.camafy.servers.ServerNetwork;

import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * The hub's side of the network mode (0.1.98): members' storage requests ({@value StorageWire#TOPIC}), carried out on the
 * hub's own store, never on another network mode. The networking mod hands over only requests from linked servers that
 * proved their secret; each is then checked as a client's packet is: the operation, every name, number and size, and the
 * namespace (registered on the hub, or one the asking member's own mods registered and told the hub of, while
 * {@code [storage] acceptMemberNamespaces} is on). A change carries a request id: the same id from the same server is
 * answered from memory for ten minutes, so a member that sends a change again after its link dropped never makes it twice.
 */
final class StorageServe {
    private static final int MAX_DECLARED = 256;
    private static final Map<String, Set<String>> DECLARED = new ConcurrentHashMap<>();
    private static final AtomicLong SERVED = new AtomicLong();
    private static final Answers ANSWERS = new Answers();

    private StorageServe() {}

    /** Requests answered since the server started. */
    static long served() {
        return SERVED.get();
    }

    /** What each member told the hub its mods use. */
    static Map<String, Set<String>> declared() {
        Map<String, Set<String>> out = new TreeMap<>();
        DECLARED.forEach((server, namespaces) -> out.put(server, new TreeSet<>(namespaces)));
        return out;
    }

    private static CompletableFuture<JsonObject> answer(StorageResult.Status status, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("status", status.name());
        if (!message.isEmpty()) o.addProperty("message", message);
        return CompletableFuture.completedFuture(o);
    }

    private static CompletableFuture<JsonObject> answer(StorageResult r) {
        return CompletableFuture.completedFuture(StorageWire.result(r));
    }

    /** A member's request (on the link's thread: everything slow goes to the store's own threads). */
    static CompletableFuture<JsonObject> handle(String from, JsonObject body) {
        SERVED.incrementAndGet();
        if (!Storage.enabled()) return answer(StorageResult.Status.DISABLED, "the hub's shared storage is switched off");
        if (ServerNetwork.role() != ServerNetwork.Role.HUB) return answer(StorageResult.Status.REFUSED, "this server isn't the network's hub");
        StorageBackend b = Storage.keeper();
        if (b == null) return answer(StorageResult.Status.UNAVAILABLE, "the hub has no store yet (its world is loading)");
        String op = StorageWire.str(body, "op");
        if (op.equals("declare")) return declare(from, body);
        if (op.equals("info")) return b.info().thenApply(StorageWire::info);

        String ns = StorageNames.namespace(StorageWire.str(body, "ns"));
        if (ns == null) return answer(StorageResult.Status.REFUSED, "no namespace");
        if (!known(from, ns)) return answer(StorageResult.Status.REFUSED, "the hub doesn't know the namespace " + ns + " (no mod there registers it, and this server didn't tell the hub of it)");
        if (op.equals("list")) {
            String after = StorageWire.str(body, "after");
            if (!after.isEmpty() && StorageNames.key(after) == null) return answer(StorageResult.Status.REFUSED, "a page must start after a key");
            long limit = StorageWire.num(body, "limit", NetworkBackend.PAGE);
            return b.list(ns, after, (int) Math.max(1, Math.min(limit, NetworkBackend.PAGE))).thenApply(StorageWire::keys);
        }
        String key = StorageNames.key(StorageWire.str(body, "key"));
        if (key == null) return answer(StorageResult.Status.REFUSED, "no key");
        if (op.equals("get")) return b.get(ns, key).thenApply(StorageWire::result);
        String rid = StorageWire.str(body, "rid");
        return switch (op) {
            case "put" -> ANSWERS.once(from, rid, () -> put(from, b, ns, key, body));
            case "delete" -> ANSWERS.once(from, rid, () -> delete(from, b, ns, key, body));
            case "add" -> ANSWERS.once(from, rid, () -> add(from, b, ns, key, body));
            case "transfer" -> ANSWERS.once(from, rid, () -> transfer(from, b, ns, key, body));
            default -> answer(StorageResult.Status.REFUSED, "no such storage operation");
        };
    }

    private static boolean known(String from, String ns) {
        if (Storage.registered(ns)) return true;
        return StorageConfig.acceptMemberNamespaces() && DECLARED.getOrDefault(from, Set.of()).contains(ns);
    }

    private static CompletableFuture<JsonObject> declare(String from, JsonObject body) {
        JsonElement list = body.get("namespaces");
        Set<String> namespaces = ConcurrentHashMap.newKeySet();
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : list.getAsJsonArray()) {
                String ns = e.isJsonPrimitive() ? StorageNames.namespace(e.getAsString()) : null;
                if (ns != null && namespaces.size() < MAX_DECLARED) namespaces.add(ns);
            }
        }
        DECLARED.put(from, namespaces);
        return answer(StorageResult.Status.OK, "");
    }

    @Nullable
    private static String tooLarge(@Nullable JsonObject value) {
        if (value == null) return null;
        int size = Mutations.size(value);
        return size > StorageConfig.maxRecordBytes() ? "the record would be " + size / 1024 + " KB, above the hub's [storage] maxRecordKilobytes" : null;
    }

    @Nullable
    private static String field(JsonObject body) {
        String f = StorageWire.str(body, "field");
        return f.isEmpty() || f.length() > 64 ? null : f;
    }

    private static CompletableFuture<JsonObject> put(String from, StorageBackend b, String ns, String key, JsonObject body) {
        JsonObject value = StorageWire.obj(body, "value");
        if (value == null) return answer(StorageResult.Status.REFUSED, "no value");
        String big = tooLarge(value);
        if (big != null) return answer(StorageResult.Status.REFUSED, big);
        long expected = StorageWire.num(body, "expect", Long.MIN_VALUE);
        long version = StorageWire.num(body, "version", 0), updated = StorageWire.num(body, "updated", 0);
        if (expected < Storage.ANY_VERSION || version < 0 || updated < 0) return answer(StorageResult.Status.REFUSED, "a version or time out of range");
        return b.put(ns, key, value, expected, version, updated).thenApply(r -> StorageWire.result(Storage.settle(r, b, from)));
    }

    private static CompletableFuture<JsonObject> delete(String from, StorageBackend b, String ns, String key, JsonObject body) {
        long expected = StorageWire.num(body, "expect", Long.MIN_VALUE);
        if (expected < Storage.ANY_VERSION) return answer(StorageResult.Status.REFUSED, "a version out of range");
        return b.delete(ns, key, expected).thenApply(r -> StorageWire.result(Storage.settle(r, b, from)));
    }

    private static CompletableFuture<JsonObject> add(String from, StorageBackend b, String ns, String key, JsonObject body) {
        String field = field(body);
        if (field == null) return answer(StorageResult.Status.REFUSED, "no field");
        if (!body.has("delta") || !body.has("floor")) return answer(StorageResult.Status.REFUSED, "no amount or floor");
        long delta = StorageWire.num(body, "delta", 0), floor = StorageWire.num(body, "floor", Storage.NO_FLOOR);
        JsonObject also = StorageWire.obj(body, "also");
        String big = tooLarge(also);
        if (big != null) return answer(StorageResult.Status.REFUSED, big);
        return b.add(ns, key, field, delta, floor, also).thenApply(r -> StorageWire.result(Storage.settle(r, b, from)));
    }

    private static CompletableFuture<JsonObject> transfer(String from, StorageBackend b, String ns, String key, JsonObject body) {
        String field = field(body);
        String to = StorageNames.key(StorageWire.str(body, "to"));
        long amount = StorageWire.num(body, "amount", 0), floor = StorageWire.num(body, "floor", Storage.NO_FLOOR);
        if (field == null || to == null || amount <= 0 || to.equals(key) || !body.has("floor")) return answer(StorageResult.Status.REFUSED, "a transfer needs a field, two different keys and an amount above zero");
        JsonObject alsoFrom = StorageWire.obj(body, "alsoFrom"), alsoTo = StorageWire.obj(body, "alsoTo");
        String big = tooLarge(alsoFrom);
        if (big == null) big = tooLarge(alsoTo);
        if (big != null) return answer(StorageResult.Status.REFUSED, big);
        return b.transfer(ns, key, to, field, amount, floor, alsoFrom, alsoTo).thenApply(r -> StorageWire.result(Storage.settle(r, b, from)));
    }

    /** Changes answered, by server and request id, for ten minutes: a change sent again is answered, not made again. */
    static final class Answers {
        private static final long KEEP_MS = 10 * 60_000L;
        private static final int MAX = 50_000;

        private record Entry(CompletableFuture<JsonObject> answer, long at) {
        }

        private final LinkedHashMap<String, Entry> map = new LinkedHashMap<>();

        synchronized CompletableFuture<JsonObject> once(String from, String rid, Supplier<CompletableFuture<JsonObject>> work) {
            if (rid.isEmpty() || rid.length() > 64) return work.get();
            long now = System.currentTimeMillis();
            Iterator<Entry> it = map.values().iterator();
            while (it.hasNext()) {
                Entry e = it.next();
                if (now - e.at() < KEEP_MS && map.size() <= MAX) break;
                it.remove();
            }
            String id = from + "/" + rid;
            Entry known = map.get(id);
            if (known != null) return known.answer();
            CompletableFuture<JsonObject> f = work.get();
            map.put(id, new Entry(f, now));
            return f;
        }
    }
}
