package net.camacraft.camafy.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.camacraft.camafy.servers.ServerNetwork;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A member's records, kept by the network's hub (0.1.98): every call is a request to the hub over the network's link
 * ({@link ServerNetwork#request}) and runs there, on the hub's own mode, so two servers can never change one record
 * past each other. The member never touches the hub's files or database, and never writes anything of its own: with
 * the link down a call answers {@link StorageResult.Status#UNAVAILABLE} at once. A call the link dropped on the way is
 * sent again (with the same request id, which the hub answers from memory, so a change happens once) when the link is
 * back within {@code [storage] requestTimeoutSeconds}; past that it answers {@link StorageResult.Status#TIMED_OUT}.
 *
 * @since 0.1.98
 */
public final class NetworkBackend implements StorageBackend {
    /** Keys a page of {@code list} carries: well under the link's megabyte a frame. */
    static final int PAGE = 2000;
    /** Where the hub's answers are worked on: those about one record in the order they came. */
    private static final Lanes ANSWERS = new Lanes(2, "Camafy storage answers", new AtomicInteger());

    @Override
    public String kind() {
        return "network";
    }

    @Override
    public String describe() {
        String hub = ServerNetwork.hubServer();
        return "the network's hub" + (hub.isEmpty() ? "" : " '" + hub + "'") + (ServerNetwork.connected() ? " (linked)" : " (the link is down)");
    }

    @Override
    public boolean shared() {
        return false;
    }

    private static long timeoutMillis() {
        return StorageConfig.timeoutSeconds() * 1000L;
    }

    private static String rid() {
        byte[] b = new byte[16];
        ThreadLocalRandom.current().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private CompletableFuture<ServerNetwork.Reply> ask(JsonObject op) {
        return ask(op, Storage.EXEC);
    }

    /** Asks the hub, the answer worked on by {@code on}; resends a request whose link dropped once the link is back, until the deadline. */
    private CompletableFuture<ServerNetwork.Reply> ask(JsonObject op, Executor on) {
        if (!ServerNetwork.connected()) {
            return CompletableFuture.completedFuture(ServerNetwork.Reply.failed(ServerNetwork.Outcome.NOT_LINKED, "the link to the hub is down"));
        }
        return attempt(op, System.currentTimeMillis() + timeoutMillis(), on);
    }

    private CompletableFuture<ServerNetwork.Reply> attempt(JsonObject op, long deadline, Executor on) {
        long left = deadline - System.currentTimeMillis();
        if (left < 200) return CompletableFuture.completedFuture(ServerNetwork.Reply.failed(ServerNetwork.Outcome.TIMED_OUT, "the hub didn't answer in time"));
        return ServerNetwork.request(StorageWire.TOPIC, op, left).thenComposeAsync(r -> {
            if (r.outcome() == ServerNetwork.Outcome.LINK_LOST && deadline - System.currentTimeMillis() > 500) {
                return linkBack(deadline).thenCompose(up -> up ? attempt(op, deadline, on) : CompletableFuture.completedFuture(r));
            }
            return CompletableFuture.completedFuture(r);
        }, on);
    }

    /** True once the link is up again, false at the deadline. */
    private static CompletableFuture<Boolean> linkBack(long deadline) {
        CompletableFuture<Boolean> out = new CompletableFuture<>();
        Runnable[] check = new Runnable[1];
        check[0] = () -> {
            if (ServerNetwork.connected()) out.complete(true);
            else if (System.currentTimeMillis() >= deadline - 200) out.complete(false);
            else Storage.TIMER.schedule(check[0], 250, TimeUnit.MILLISECONDS);
        };
        Storage.TIMER.schedule(check[0], 250, TimeUnit.MILLISECONDS);
        return out;
    }

    /** Why there is no answer, as a status: a write that may have happened is TIMED_OUT, a read UNAVAILABLE. */
    private static StorageResult.Status failure(ServerNetwork.Reply r, boolean write) {
        return switch (r.outcome()) {
            case LINK_LOST, TIMED_OUT -> write ? StorageResult.Status.TIMED_OUT : StorageResult.Status.UNAVAILABLE;
            case REFUSED, ERROR -> StorageResult.Status.FAILED;
            default -> StorageResult.Status.UNAVAILABLE;
        };
    }

    private static String failureMessage(ServerNetwork.Reply r, boolean write) {
        String why = switch (r.outcome()) {
            case NOT_LINKED -> "the link to the hub is down: nothing was done";
            case LINK_LOST -> write ? "the link to the hub dropped during the call: it may or may not have happened" : "the link to the hub dropped";
            case TIMED_OUT -> "the hub didn't answer in " + StorageConfig.timeoutSeconds() + " s" + (write ? ": it may or may not have happened" : "");
            case NO_HANDLER -> "the hub has no shared storage (it needs Camafy 0.1.98 or later)";
            case UNSUPPORTED -> "the server network's mod carries no requests (CamaCraft Networking 0.1.4 or later is needed)";
            default -> "the hub";
        };
        return r.message().isEmpty() || r.outcome() == ServerNetwork.Outcome.NOT_LINKED ? why : why + ": " + r.message();
    }

    private CompletableFuture<StorageResult> record(JsonObject op, String ns, String key, boolean write) {
        if (write) op.addProperty("rid", rid());
        Executor lane = ANSWERS.of(ns, key);
        return ask(op, lane).thenApplyAsync(r -> r.ok() ? StorageWire.result(r.body(), ns, key)
                : StorageResult.of(failure(r, write), ns, key, failureMessage(r, write)), lane);
    }

    private static JsonObject op(String name, String ns, String key) {
        JsonObject o = new JsonObject();
        o.addProperty("op", name);
        o.addProperty("ns", ns);
        if (key != null) o.addProperty("key", key);
        return o;
    }

    // ------------------------------------------------------------------ calls

    @Override
    public CompletableFuture<StorageResult> get(String ns, String key) {
        return record(op("get", ns, key), ns, key, false);
    }

    @Override
    public CompletableFuture<StorageResult> put(String ns, String key, JsonObject value, long expected, long version, long updated) {
        JsonObject o = op("put", ns, key);
        o.add("value", value.deepCopy());
        o.addProperty("expect", expected);
        if (version > 0) o.addProperty("version", version);
        if (updated > 0) o.addProperty("updated", updated);
        return record(o, ns, key, true);
    }

    @Override
    public CompletableFuture<StorageResult> delete(String ns, String key, long expected) {
        JsonObject o = op("delete", ns, key);
        o.addProperty("expect", expected);
        return record(o, ns, key, true);
    }

    @Override
    public CompletableFuture<StorageKeys> list(String ns, String after, int limit) {
        JsonObject o = op("list", ns, null);
        o.addProperty("after", after);
        o.addProperty("limit", Math.min(limit, PAGE));
        return ask(o).thenApplyAsync(r -> r.ok() ? StorageWire.keys(r.body()) : StorageKeys.failed(failure(r, false), failureMessage(r, false)), Storage.EXEC);
    }

    @Override
    public CompletableFuture<StorageResult> add(String ns, String key, String field, long delta, long floor, @Nullable JsonObject also) {
        JsonObject o = op("add", ns, key);
        o.addProperty("field", field);
        o.addProperty("delta", delta);
        o.addProperty("floor", floor);
        if (also != null) o.add("also", also.deepCopy());
        return record(o, ns, key, true);
    }

    @Override
    public CompletableFuture<StorageResult> transfer(String ns, String from, String to, String field, long amount, long floor,
                                                     @Nullable JsonObject alsoFrom, @Nullable JsonObject alsoTo) {
        JsonObject o = op("transfer", ns, from);
        o.addProperty("to", to);
        o.addProperty("field", field);
        o.addProperty("amount", amount);
        o.addProperty("floor", floor);
        if (alsoFrom != null) o.add("alsoFrom", alsoFrom.deepCopy());
        if (alsoTo != null) o.add("alsoTo", alsoTo.deepCopy());
        return record(o, ns, from, true);
    }

    @Override
    public CompletableFuture<StorageInfo> info() {
        long start = System.nanoTime();
        JsonObject o = new JsonObject();
        o.addProperty("op", "info");
        return ask(o).thenApplyAsync(r -> {
            if (!r.ok()) return StorageInfo.failed(failure(r, false), describe(), failureMessage(r, false));
            StorageInfo hub = StorageWire.info(r.body());
            return new StorageInfo(hub.status(), hub.message(), "the hub (" + hub.backend() + ")", hub.counts(), (System.nanoTime() - start) / 1_000_000);
        }, Storage.EXEC);
    }

    /** Tells the hub which namespaces this server's mods use, so it answers for them. */
    CompletableFuture<Boolean> declare(Collection<String> namespaces) {
        JsonObject o = new JsonObject();
        o.addProperty("op", "declare");
        JsonArray a = new JsonArray();
        for (String ns : namespaces) a.add(ns);
        o.add("namespaces", a);
        return ask(o).thenApply(r -> r.ok() && StorageWire.status(StorageWire.str(r.body(), "status")) == StorageResult.Status.OK);
    }

    @Override
    public void close() {
        // nothing of its own: the link belongs to the networking mod
    }
}
