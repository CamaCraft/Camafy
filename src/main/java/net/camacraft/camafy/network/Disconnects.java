package net.camacraft.camafy.network;

import net.camacraft.camafy.Camafy;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Why each player last left the server, and what kind of leaving it was (0.1.97). Nothing in the game keeps this: the
 * reason a connection ended is logged and dropped. A mod that treats a player's own choice to leave differently from a
 * lost connection (Game Start gives a perk's use back to a player whose connection was lost, and uses it up for one who
 * quit) asks here, in its logout handling: the record is made before the player is taken off the server, so it is the
 * current one for the whole of {@code PlayerLoggedOutEvent}.
 *
 * <p>The kinds:
 * <ul>
 *   <li>{@link Kind#QUIT}: the connection ended of itself after the client said goodbye. A client with Camafy says
 *   goodbye on the channel {@code camafy:session} as it leaves a world (the game's own disconnect, from the pause menu
 *   or by closing the game), before the connection closes; however the close then goes (no reason, or the
 *   "ClosedChannelException" or reset of a server still writing to it), it is the player's quit.</li>
 *   <li>{@link Kind#LOST}: the connection ended without the client's goodbye or the server's word: a time-out
 *   ({@code disconnect.timeout}, the read time-out or the missed keep-alive), a network error
 *   ({@code disconnect.genericReason}, "Connection reset" and the like), or a client that vanished (its game crashed or
 *   was killed: the connection closed with no reason and no goodbye).</li>
 *   <li>{@link Kind#KICKED}: the server ended it with a reason of its own while the connection was open: a kick by
 *   staff or a mod, a ban, the idle kick, the packet rate limit, the server stopping.</li>
 * </ul>
 * The connection's own reason is kept as the game has it: the translation key ({@code multiplayer.disconnect.generic}
 * when the other side closed it, so none was set) and the text. Records are kept for the last 512 players.
 *
 * <p>{@code -Dcamafy.disconnectReasons=false} keeps nothing: {@link #last} answers null, and a mod falls back on what
 * it does without a reason.
 */
public final class Disconnects {

    /** What kind of leaving a disconnect was. */
    public enum Kind { QUIT, LOST, KICKED }

    /**
     * One disconnect: who, which kind, the reason's translation key (or "" for a literal reason), its text, whether
     * the client said goodbye first, and when (milliseconds since the epoch).
     */
    public record Disconnect(UUID player, String name, Kind kind, String reason, String text, boolean goodbye, long at) {}

    public static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("camafy.disconnectReasons"));

    /** {@code camafy:session}: the client's goodbye. Optional on both sides; protocol 1. */
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("session"), "1");

    /** A goodbye counts for this long (a client says it the moment before it closes the connection). */
    private static final long GOODBYE_MS = 30_000;
    private static final int KEEP = 512;

    private static final Map<UUID, Long> GOODBYES = new ConcurrentHashMap<>();
    /** The kind the server's own disconnect gave a player, while their connection closes. */
    private static final Map<UUID, Kind> SENT = new ConcurrentHashMap<>();
    private static final Map<UUID, Disconnect> LAST = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Disconnect> eldest) {
            return size() > KEEP;
        }
    };
    private static boolean registered;

    private Disconnects() {}

    public static synchronized void init(IEventBus bus) {
        if (registered) return;
        registered = true;
        NET.serverbound(Goodbye.class, Goodbye::encode, Goodbye::decode, Goodbye::handle);
        bus.addListener(Disconnects::onLogin);
    }

    // ------------------------------------------------------------------ asking

    /** The player's last disconnect on this server since it started, or null (none, or the switch is off). */
    @Nullable
    public static Disconnect last(UUID player) {
        synchronized (LAST) {
            return LAST.get(player);
        }
    }

    /**
     * The kind of the disconnect a player is in the middle of (from the start of their disconnect to the end of
     * {@code PlayerLoggedOutEvent}), or null when they are not leaving the server or nothing was recorded.
     */
    @Nullable
    public static Kind leaving(ServerPlayer player) {
        if (!player.hasDisconnected()) return null;
        Disconnect d = last(player.getUUID());
        return d == null || System.currentTimeMillis() - d.at() > 60_000 ? null : d.kind();
    }

    /**
     * The kind a disconnect with this reason is: {@code serverSent} when the server's own disconnect named the
     * reason while the connection was open, {@code goodbye} when the client said goodbye first. A pure rule, for tests.
     */
    public static Kind classify(String reasonKey, @Nullable Kind serverSent, boolean goodbye) {
        if (serverSent != null) return serverSent;
        return switch (reasonKey) {
            // the connection ended of itself: the other side closed it (no reason was set, or the end of the stream),
            // a network error, a time-out. After the client's goodbye that is its quit, however the close went (a
            // client's close often ends in "ClosedChannelException" or a reset as the server still writes to it).
            case "multiplayer.disconnect.generic", "disconnect.endOfStream", "disconnect.genericReason", "disconnect.timeout" ->
                    goodbye ? Kind.QUIT : Kind.LOST;
            // anything else was closed by something on the server with a reason of its own: the packet rate limit, a mod
            default -> Kind.KICKED;
        };
    }

    /** A reason's translation key, or "" when it is a literal text. */
    public static String keyOf(@Nullable Component reason) {
        return reason != null && reason.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    // ------------------------------------------------------------------ from the mixins

    /**
     * The server ends a player's connection ({@code ServerGamePacketListenerImpl.disconnect}): a kick, unless the reason
     * is the keep-alive's time-out. Only while the connection is open: one already closed was ended by its own reason.
     */
    public static void serverSent(ServerPlayer player, @Nullable Connection connection, @Nullable Component reason) {
        if (!ENABLED || player == null || connection == null || !connection.isConnected()) return;
        SENT.putIfAbsent(player.getUUID(), "disconnect.timeout".equals(keyOf(reason)) ? Kind.LOST : Kind.KICKED);
    }

    /** The connection has ended ({@code ServerGamePacketListenerImpl.onDisconnect}, before the player leaves the list). */
    public static void ended(ServerPlayer player, @Nullable Component reason) {
        if (!ENABLED || player == null) return;
        UUID id = player.getUUID();
        Kind sent = SENT.remove(id);
        Long bye = GOODBYES.remove(id);
        long now = System.currentTimeMillis();
        boolean goodbye = bye != null && now - bye <= GOODBYE_MS;
        String key = keyOf(reason);
        Kind kind = classify(key, sent, goodbye);
        String text = reason == null ? "" : reason.getString();
        Disconnect d = new Disconnect(id, player.getGameProfile().getName(), kind, key, text, goodbye, now);
        synchronized (LAST) {
            LAST.put(id, d);
        }
        Camafy.LOGGER.info("[Camafy] {} left the server: {} ({}{})", d.name(), kind, key.isEmpty() ? text : key, goodbye ? ", said goodbye" : "");
    }

    /** The client's goodbye arrived (on the network thread, before the connection's close is seen). */
    static void goodbye(@Nullable ServerPlayer player) {
        if (ENABLED && player != null) GOODBYES.put(player.getUUID(), System.currentTimeMillis());
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        UUID id = event.getEntity().getUUID();
        GOODBYES.remove(id);
        SENT.remove(id);
    }

    /** For the client: says goodbye to a server that listens, as the client leaves its world. */
    public static void sayGoodbye(@Nullable Connection connection) {
        if (!ENABLED || connection == null || !connection.isConnected()) return;
        if (!NET.raw().isRemotePresent(connection)) return;
        NET.raw().sendTo(new Goodbye(), connection, net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER);
    }

    // ------------------------------------------------------------------ the message

    /** The client is about to close the connection by its own choice. No content. */
    public record Goodbye() {
        static void encode(Goodbye m, FriendlyByteBuf buf) {
        }

        static Goodbye decode(FriendlyByteBuf buf) {
            return new Goodbye();
        }

        static void handle(Goodbye m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            // recorded on the network thread, so it is in before the close behind it is handled on the server thread
            if (c.getDirection().getReceptionSide().isServer()) goodbye(c.getSender());
            c.setPacketHandled(true);
        }
    }
}
