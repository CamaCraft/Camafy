package net.camacraft.camafy.servers;

import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The server network as other mods see it (0.1.51; CamaCraft Networking provides it, and without it every call is a
 * harmless no-op), so a mod such as Game Start can be network-aware without depending on the networking mod.
 *
 * <p>Two things cross servers, both under Joe's rule (no remote commands, ever):</p>
 * <ul>
 *   <li><b>Announcements</b>: read-only data a server publishes about itself under a topic (Game Start's open games
 *   under {@code gamestart:games}); every other server can read them ({@link #remote}). They let nobody do anything.</li>
 *   <li><b>Transfers with an intent</b> ({@link #send}): a player moved to another server with a typed reason
 *   ({@code gamestart:join} and the game's id). The destination asks its own {@link IntentHandler} first, which may
 *   refuse, and runs it once the player has arrived. A server never acts on another's say-so beyond that.</li>
 * </ul>
 * Server thread only.
 */
public final class ServerNetwork {
    /** What CamaCraft Networking implements. */
    public interface Provider {
        /** This server's id in the network, or "" when it isn't linked. */
        String thisServer();

        /** Whether the network can move players right now (linked and the hub reachable). */
        boolean connected();

        /** Replaces this server's announcements under {@code topic} (an empty list withdraws them). */
        void publish(String topic, List<JsonObject> items);

        /** Every other online server's announcements under {@code topic}, by server id. */
        Map<String, List<JsonObject>> remote(String topic);

        /** Sends {@code player} to {@code server}; returns why it can't, or null. */
        @Nullable
        String send(ServerPlayer player, String server, @Nullable String arrival, @Nullable Intent intent);

        /** The server {@code player} last came from by transfer, or null. */
        @Nullable
        String cameFrom(ServerPlayer player);

        /**
         * This server's place in the network from its saved identity (0.1.98), known from the moment the server starts
         * (before its link is up). A provider older than 0.1.98 answers from {@link #thisServer()} alone, so the hub
         * then looks like a member: {@link #requestsSupported()} is false for such a provider and nothing relies on it.
         */
        default Role role() {
            return thisServer().isEmpty() ? Role.NONE : Role.MEMBER;
        }

        /** The hub's server id, or "" when it is not known (not linked yet). (0.1.98) */
        default String hubServer() {
            return "";
        }

        /** Whether this provider carries requests and notices (0.1.98; CamaCraft Networking 0.1.4 and later). */
        default boolean requestsSupported() {
            return false;
        }

        /**
         * Sends a request to the hub and completes with its answer, or with why there is none. Never completes
         * exceptionally. (0.1.98)
         */
        default CompletableFuture<Reply> request(String topic, JsonObject body, long timeoutMillis) {
            return CompletableFuture.completedFuture(Reply.failed(Outcome.UNSUPPORTED, "the server network's mod carries no requests (CamaCraft Networking 0.1.4 or later is needed)"));
        }

        /** Sends a notice through the hub to every other linked server; nothing when not linked. (0.1.98) */
        default void notice(String topic, JsonObject body) {
        }

        /**
         * The players who left this server by a transfer a moment ago, with the server each went to (0.1.158): they are
         * between servers, logging in to the next one, and in no server's player list until they arrive. A provider
         * keeps each for about a minute, or until the player logs in here again. Server thread.
         */
        default List<Departure> departures() {
            return List.of();
        }
    }

    /**
     * A player who left this server by a transfer (0.1.158): their id and name, the server they went to and when they
     * left (milliseconds, this server's clock).
     */
    public record Departure(UUID player, String name, String server, long at) {
        public Departure {
            if (name == null) name = "";
            if (server == null) server = "";
        }
    }

    /** A server's place in the network (0.1.98). */
    public enum Role {
        /** Not in a network (no identity, singleplayer, or no networking mod). */
        NONE,
        /** The hub: the coordinator runs here, and requests from members are answered here. */
        HUB,
        /** A member: linked (or linking) to the hub. */
        MEMBER
    }

    /** How a request ended (0.1.98). */
    public enum Outcome {
        /** The hub answered; the body is the answer. */
        OK,
        /** This server is not linked to a hub right now: the request was not sent. */
        NOT_LINKED,
        /** The link dropped after the request was sent: it may or may not have been carried out. */
        LINK_LOST,
        /** No answer in time: it may or may not have been carried out. */
        TIMED_OUT,
        /** The hub has no handler for the topic. */
        NO_HANDLER,
        /** The hub refused it (too many requests in flight, a malformed request). */
        REFUSED,
        /** The hub's handler failed. */
        ERROR,
        /** The networking mod carries no requests. */
        UNSUPPORTED
    }

    /** A request's answer: the outcome, the handler's body (empty unless OK) and a message for people. (0.1.98) */
    public record Reply(Outcome outcome, JsonObject body, String message) {
        public Reply {
            if (outcome == null) outcome = Outcome.ERROR;
            if (body == null) body = new JsonObject();
            if (message == null) message = "";
        }

        public boolean ok() {
            return outcome == Outcome.OK;
        }

        public static Reply ok(JsonObject body) {
            return new Reply(Outcome.OK, body, "");
        }

        public static Reply failed(Outcome outcome, String message) {
            return new Reply(outcome, new JsonObject(), message);
        }
    }

    /**
     * Answers requests under one topic on the hub (0.1.98). Runs on the link's thread: hand slow work to a thread of
     * your own and complete the future from there. {@code fromServer} is the authenticated id of the server that asked.
     * The body is data: check everything in it as a serverbound packet is checked.
     */
    @FunctionalInterface
    public interface RequestHandler {
        CompletableFuture<JsonObject> handle(String fromServer, JsonObject body);
    }

    /** Hears notices under one topic (0.1.98). Runs on the link's thread. {@code fromServer} is authenticated. */
    @FunctionalInterface
    public interface NoticeHandler {
        void notice(String fromServer, JsonObject body);
    }

    /** Why a player is sent somewhere: a kind ({@code <modid>:<name>}) and its data. */
    public record Intent(String kind, JsonObject data) {
    }

    /** A mod's handling of one kind of intent, on the destination. */
    public interface IntentHandler {
        /**
         * Before the destination accepts the player (on its server thread), why it won't take them for this, or null to
         * take them. The player isn't here yet: only their id and name.
         */
        @Nullable
        String check(UUID player, String name, JsonObject data);

        /** The player arrived for this (server thread, after they were placed). */
        void arrive(ServerPlayer player, JsonObject data);
    }

    private static volatile Provider provider;
    private static final Map<String, IntentHandler> HANDLERS = new ConcurrentHashMap<>();
    private static final Map<String, RequestHandler> REQUEST_HANDLERS = new ConcurrentHashMap<>();
    private static final Map<String, NoticeHandler> NOTICE_HANDLERS = new ConcurrentHashMap<>();

    private ServerNetwork() {}

    /** For CamaCraft Networking. */
    public static void setProvider(Provider p) {
        provider = p;
    }

    /** Registers what to do with players sent here for {@code kind}. */
    public static void handle(String kind, IntentHandler handler) {
        HANDLERS.put(kind, handler);
    }

    /** Whether this server is in a network at all. */
    public static boolean available() {
        Provider p = provider;
        return p != null && !p.thisServer().isEmpty();
    }

    public static boolean connected() {
        Provider p = provider;
        return p != null && p.connected();
    }

    public static String thisServer() {
        Provider p = provider;
        return p == null ? "" : p.thisServer();
    }

    public static void publish(String topic, List<JsonObject> items) {
        Provider p = provider;
        if (p != null) p.publish(topic, items);
    }

    public static Map<String, List<JsonObject>> remote(String topic) {
        Provider p = provider;
        return p == null ? Map.of() : p.remote(topic);
    }

    @Nullable
    public static String send(ServerPlayer player, String server, @Nullable String arrival, @Nullable Intent intent) {
        Provider p = provider;
        return p == null ? "this server isn't in a server network" : p.send(player, server, arrival, intent);
    }

    @Nullable
    public static String cameFrom(ServerPlayer player) {
        Provider p = provider;
        return p == null ? null : p.cameFrom(player);
    }

    /** For the provider: the destination's answer to a transfer that names {@code intent}. */
    @Nullable
    public static String check(UUID player, String name, Intent intent) {
        IntentHandler h = HANDLERS.get(intent.kind());
        if (h == null) return "this server doesn't take players for " + intent.kind();
        try {
            return h.check(player, name, intent.data());
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy: the {} intent check failed: {}", intent.kind(), e.toString());
            return "this server couldn't check that";
        }
    }

    /** For the provider: a player arrived for {@code intent}. */
    public static void arrive(ServerPlayer player, Intent intent) {
        IntentHandler h = HANDLERS.get(intent.kind());
        if (h == null) return;
        try {
            h.arrive(player, intent.data());
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy: the {} intent failed for {}: {}", intent.kind(), player.getGameProfile().getName(), e.toString());
        }
    }

    // ------------------------------------------------------------------ requests and notices (0.1.98)
    // Typed records only: a topic ({@code <modid>:<name>}) and a JSON body, never command text (Joe's rule). Members
    // ask the hub; the hub answers with whatever handler registered for the topic, and passes notices on to every other
    // linked server. These calls are safe from any thread.

    /** This server's place in the network: {@link Role#NONE} without a networking mod. */
    public static Role role() {
        Provider p = provider;
        if (p == null) return Role.NONE;
        try {
            Role r = p.role();
            return r == null ? Role.NONE : r;
        } catch (RuntimeException | AbstractMethodError e) {
            return Role.NONE;
        }
    }

    /** The hub's server id, or "" when not known. */
    public static String hubServer() {
        Provider p = provider;
        if (p == null) return "";
        try {
            String h = p.hubServer();
            return h == null ? "" : h;
        } catch (RuntimeException | AbstractMethodError e) {
            return "";
        }
    }

    /** Whether the networking mod carries requests and notices (CamaCraft Networking 0.1.4 or later). */
    public static boolean requestsSupported() {
        Provider p = provider;
        if (p == null) return false;
        try {
            return p.requestsSupported();
        } catch (RuntimeException | AbstractMethodError e) {
            return false;
        }
    }

    /**
     * Asks the hub: the handler registered there for {@code topic} answers. Completes (never exceptionally) with the
     * answer or with why there is none; {@link Outcome#LINK_LOST} and {@link Outcome#TIMED_OUT} mean the request may
     * have been carried out. Not for the hub itself (it has no hub to ask): answer locally there.
     */
    public static CompletableFuture<Reply> request(String topic, JsonObject body, long timeoutMillis) {
        Provider p = provider;
        if (p == null) return CompletableFuture.completedFuture(Reply.failed(Outcome.NOT_LINKED, "this server isn't in a server network"));
        try {
            CompletableFuture<Reply> f = p.request(topic, body, timeoutMillis);
            if (f == null) return CompletableFuture.completedFuture(Reply.failed(Outcome.ERROR, "the network gave no answer"));
            return f.handle((r, e) -> e != null ? Reply.failed(Outcome.ERROR, "the request failed: " + e) : r == null ? Reply.failed(Outcome.ERROR, "the network gave no answer") : r);
        } catch (RuntimeException | AbstractMethodError e) {
            return CompletableFuture.completedFuture(Reply.failed(Outcome.UNSUPPORTED, "the server network's mod carries no requests: " + e));
        }
    }

    /** Sends a notice to every other linked server (through the hub); nothing when not linked. */
    public static void notice(String topic, JsonObject body) {
        Provider p = provider;
        if (p == null) return;
        try {
            p.notice(topic, body);
        } catch (RuntimeException | AbstractMethodError e) {
            Camafy.LOGGER.debug("Camafy: a {} notice could not be sent: {}", topic, e.toString());
        }
    }

    /**
     * The players who left this server by a transfer moments ago and are on their way to another server of the network
     * (0.1.158; empty without a networking mod or with one older than CamaCraft Networking 0.1.16). Such a player is in
     * no server's player list until they arrive: a mod that tells the network who is online (CamaCraft Social) lists
     * them as on their way, so a whisper to them waits for them instead of finding them offline.
     */
    public static List<Departure> departures() {
        Provider p = provider;
        if (p == null) return List.of();
        try {
            List<Departure> d = p.departures();
            return d == null ? List.of() : d;
        } catch (RuntimeException | AbstractMethodError e) {
            return List.of();
        }
    }

    /** Where {@code player} went when they left this server by a transfer moments ago, or null (0.1.158). */
    @Nullable
    public static Departure departure(UUID player) {
        if (player == null) return null;
        for (Departure d : departures()) if (player.equals(d.player())) return d;
        return null;
    }

    /** Registers what answers requests under {@code topic} when this server is the hub. */
    public static void serve(String topic, RequestHandler handler) {
        if (topic != null && handler != null) REQUEST_HANDLERS.put(topic, handler);
    }

    /** Registers what hears notices under {@code topic}. */
    public static void onNotice(String topic, NoticeHandler handler) {
        if (topic != null && handler != null) NOTICE_HANDLERS.put(topic, handler);
    }

    /** For the provider (on the hub): a request from {@code fromServer} (an authenticated link). Never completes exceptionally. */
    public static CompletableFuture<Reply> answer(String fromServer, String topic, JsonObject body) {
        RequestHandler h = topic == null ? null : REQUEST_HANDLERS.get(topic);
        if (h == null) return CompletableFuture.completedFuture(Reply.failed(Outcome.NO_HANDLER, "the hub has nothing that answers " + topic));
        try {
            CompletableFuture<JsonObject> f = h.handle(fromServer, body == null ? new JsonObject() : body);
            if (f == null) return CompletableFuture.completedFuture(Reply.failed(Outcome.ERROR, "the hub's " + topic + " handler gave no answer"));
            return f.handle((o, e) -> {
                if (e != null) {
                    Camafy.LOGGER.warn("Camafy: the {} request from {} failed: {}", topic, fromServer, e.toString());
                    return Reply.failed(Outcome.ERROR, "the hub's " + topic + " handler failed");
                }
                return o == null ? Reply.failed(Outcome.ERROR, "the hub's " + topic + " handler gave no answer") : Reply.ok(o);
            });
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy: the {} request from {} failed: {}", topic, fromServer, e.toString());
            return CompletableFuture.completedFuture(Reply.failed(Outcome.ERROR, "the hub's " + topic + " handler failed"));
        }
    }

    /** For the provider: a notice from {@code fromServer} (an authenticated link). */
    public static void noticed(String fromServer, String topic, JsonObject body) {
        NoticeHandler h = topic == null ? null : NOTICE_HANDLERS.get(topic);
        if (h == null || body == null) return;
        try {
            h.notice(fromServer, body);
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy: a {} notice from {} failed: {}", topic, fromServer, e.toString());
        }
    }
}
