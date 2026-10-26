package net.camacraft.camafy.servers;

import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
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
}
