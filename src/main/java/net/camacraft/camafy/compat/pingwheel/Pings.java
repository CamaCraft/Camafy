package net.camacraft.camafy.compat.pingwheel;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Ping Wheel's pings (the pack's way of marking a place or an entity for others) for minigame hosts, through Ping
 * Wheel's own packets, so a ping looks and sounds as every other ping does:
 * <ul>
 *   <li><b>Who sees a player's ping.</b> Ping Wheel's server sends a ping to everyone in the sender's channel, and in
 *       its default channel to those its team integration puts with the sender (a Simple Voice Chat group, an FTB team,
 *       a vanilla team), or to everyone when its server is set to global; a client then drops a ping whose channel is not
 *       its own. While a host has a say over a player ({@link MatchPolicies#markAudience}: a match's teammates, or
 *       everyone in the match), Camafy delivers that player's pings itself to exactly that audience, each in the
 *       receiver's own channel so their client keeps it, after Ping Wheel's own rate limit; nobody else gets them,
 *       whatever channel or team they share with the sender. A player a host refuses pings ({@code pingwheel:ping}
 *       through {@link MatchPolicies#mayUse}) pings nobody.</li>
 *   <li><b>Everyone else's pings in the default channel</b> (0.1.139, patch {@code ping_wheel_circle}): delivered the
 *       same way to the pinger's circle alone ({@link PingCircle}: party, faction, friends, a match's team), not to
 *       everyone Ping Wheel would put with them; a named channel stays Ping Wheel's.</li>
 *   <li><b>What a ping was.</b> A listener ({@link #listen}) hears every ping Camafy delivers for a host: the sender,
 *       the place, and the entity pinged when it is in the sender's world. It can drop the ping.</li>
 *   <li><b>A ping from the server.</b> {@link #show} makes a ping appear for chosen players at a place or on an entity.</li>
 * </ul>
 *
 * <p>What a client says is a client's word: a ping's place must be finite and within Ping Wheel's reach (2048 blocks)
 * of the sender, an entity is looked up only in the sender's world, and Ping Wheel's rate limit counts it. Switch:
 * {@code -Dcamafy.pingWheelRouting=false}. With Ping Wheel missing, or changed so its packets are not what this was
 * written for, one log line, and Ping Wheel runs as it does on its own.
 *
 * @since 0.1.95
 */
public final class Pings {
    public static final ResourceLocation PING = new ResourceLocation("pingwheel", "ping");
    private static final boolean SWITCHED_ON = !"false".equals(System.getProperty("camafy.pingWheelRouting"));
    /** Ping Wheel's own longest ping distance. */
    private static final double REACH = 2048.0;
    /** Who a ping the server makes is from: no player's id, so it replaces no player's ping. */
    public static final UUID SERVER_AUTHOR = UUID.nameUUIDFromBytes("camafy:server-ping".getBytes(java.nio.charset.StandardCharsets.UTF_8));

    /** Told of every ping Camafy delivers for a host; false drops it. Server thread. */
    @FunctionalInterface
    public interface Listener {
        boolean pinged(ServerPlayer sender, Vec3 place, @Nullable Entity entity);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static boolean looked, works;
    private static Method channel, pos, entity, sequence, dimension, corrupt, sendToClient, checkExceeded, rateLimit, playerTracking, defaultChannelMode;
    private static Constructor<?> toClient, rateLimiter;
    private static Object network;
    private static Field channels, rates, serverConfig;
    private static int serverSequence = 1 << 30;
    private static long delivered, refused;

    private Pings() {}

    /** Whether Ping Wheel is there and its packets can be reached. */
    public static boolean available() {
        if (!looked) look();
        return works;
    }

    public static void listen(Listener listener) {
        LISTENERS.add(listener);
    }

    public static void unlisten(Listener listener) {
        LISTENERS.remove(listener);
    }

    /** Pings Camafy delivered for hosts, and pings it dropped (refused, out of reach, over the rate). */
    public static long delivered() { return delivered; }
    public static long dropped() { return refused; }

    private static void look() {
        looked = true;
        if (!SWITCHED_ON || !ModPresence.isLoaded("pingwheel")) return;
        try {
            Class<?> fromClient = Class.forName("nx.pingwheel.common.network.PingLocationC2SPacket");
            channel = fromClient.getMethod("channel");
            pos = fromClient.getMethod("pos");
            entity = fromClient.getMethod("entity");
            sequence = fromClient.getMethod("sequence");
            dimension = fromClient.getMethod("dimension");
            corrupt = fromClient.getMethod("isCorrupt");
            Class<?> packet = Class.forName("nx.pingwheel.common.network.IPacket");
            Class<?> s2c = Class.forName("nx.pingwheel.common.network.PingLocationS2CPacket");
            toClient = s2c.getConstructor(String.class, Vec3.class, UUID.class, int.class, int.class, UUID.class);
            Class<?> service = Class.forName("nx.pingwheel.common.platform.IPlatformNetworkService");
            network = service.getField("INSTANCE").get(null);
            sendToClient = service.getMethod("sendToClient", packet, ServerPlayer.class);
            Class<?> core = Class.forName("nx.pingwheel.common.core.ServerCore");
            channels = core.getDeclaredField("PLAYER_CHANNELS");
            channels.setAccessible(true);
            try {
                rates = core.getDeclaredField("PLAYER_RATES");
                rates.setAccessible(true);
                Class<?> limiter = Class.forName("nx.pingwheel.common.util.RateLimiter");
                rateLimiter = limiter.getConstructor();
                checkExceeded = limiter.getMethod("checkExceeded");
                serverConfig = core.getDeclaredField("SERVER_CONFIG");
                serverConfig.setAccessible(true);
                Class<?> config = Class.forName("nx.pingwheel.common.config.ServerConfig");
                rateLimit = config.getMethod("getRateLimit");
                playerTracking = config.getMethod("isPlayerTrackingEnabled");
                try {
                    defaultChannelMode = config.getMethod("getDefaultChannelMode");
                } catch (ReflectiveOperationException | RuntimeException e) {
                    defaultChannelMode = null;   // 0.1.139: the circle then never asks whether Ping Wheel's default channel is off
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                rates = null;   // no rate limit of Ping Wheel's: Camafy delivers without one
            }
            works = network != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            works = false;
            Camafy.LOGGER.warn("[Camafy] Ping Wheel is not the 1.12 its match routing was written for ({}): pings follow Ping Wheel's own rules", e.toString());
        }
    }

    // ------------------------------------------------------------ a player's ping

    /**
     * A player pinged (Camafy's hook at the head of Ping Wheel's {@code ServerCore.onPingLocation}). True when Camafy took
     * the ping (delivered or dropped it), false to let Ping Wheel handle it as it would on its own.
     */
    public static boolean pinged(MinecraftServer server, ServerPlayer sender, Object packet) {
        if (!available() || sender == null || packet == null) return false;
        try {
            if ((Boolean) corrupt.invoke(packet)) return false;   // Ping Wheel tells the player and logs it
            boolean refuse = !MatchPolicies.mayUse(sender, PING);
            java.util.Collection<ServerPlayer> audience = refuse ? null : MatchPolicies.markAudience(sender);
            boolean circle = false;
            if (!refuse && audience == null) {
                // 0.1.139, patch ping_wheel_circle: a ping in the default channel goes to the pinger's circle only
                // (PingCircle); a named channel, and everything while Ping Wheel's default channel is off, stay Ping Wheel's
                String asked = (String) channel.invoke(packet);
                if (!PingCircle.on() || (asked != null && !asked.isEmpty()) || defaultChannelDisabled()) return false;
                Map<UUID, String> listening = channelMap();
                audience = PingCircle.audience(sender, server.getPlayerList().getPlayers(), p -> {
                    String theirs = listening.get(p.getUUID());
                    return theirs == null || theirs.isEmpty();
                }, PingCircleConfig.relations(), PingCircle.FACTS);
                circle = true;
            }
            if (refuse || overRate(sender)) {
                refused++;
                return true;
            }
            Vec3 place = (Vec3) pos.invoke(packet);
            if (place == null || !Double.isFinite(place.x) || !Double.isFinite(place.y) || !Double.isFinite(place.z)
                    || place.distanceToSqr(sender.position()) > REACH * REACH) {
                refused++;
                return true;
            }
            UUID target = (UUID) entity.invoke(packet);
            Entity pinged = target == null ? null : sender.serverLevel().getEntity(target);
            if (pinged != null && pinged.distanceToSqr(sender) > REACH * REACH) pinged = null;
            if (!circle) for (Listener listener : LISTENERS) {   // a host's listeners hear the pings routed for hosts only
                try {
                    if (!listener.pinged(sender, place, pinged)) {
                        refused++;
                        return true;
                    }
                } catch (RuntimeException e) {
                    Camafy.LOGGER.error("[Camafy] a ping listener failed", e);
                }
            }
            UUID shown = target;
            if (pinged instanceof ServerPlayer && !playerTracking()) shown = null;   // Ping Wheel's own rule
            int seq = (Integer) sequence.invoke(packet), dim = (Integer) dimension.invoke(packet);
            String own = (String) channel.invoke(packet);
            keepChannel(sender, own == null ? "" : own);
            Map<UUID, ServerPlayer> to = new LinkedHashMap<>();
            to.put(sender.getUUID(), sender);
            for (ServerPlayer p : audience) if (p != null && !p.hasDisconnected()) to.putIfAbsent(p.getUUID(), p);
            for (ServerPlayer p : to.values()) {
                String theirs = p == sender ? own : channelOf(p);
                sendToClient.invoke(network, toClient.newInstance(theirs, place, shown, seq, dim, sender.getUUID()), p);
            }
            if (!circle) delivered++;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            works = false;
            Camafy.LOGGER.warn("[Camafy] Ping Wheel refused a ping Camafy delivered ({}): pings follow Ping Wheel's own rules from now on", e.toString());
            return false;
        }
    }

    private static boolean playerTracking() {
        if (playerTracking == null || serverConfig == null) return true;
        try {
            return (Boolean) playerTracking.invoke(serverConfig.get(null));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /** Ping Wheel's own rate limit for the player, counted as Ping Wheel counts it. */
    @SuppressWarnings("unchecked")
    private static boolean overRate(ServerPlayer player) throws ReflectiveOperationException {
        if (rates == null) return false;
        Object config = serverConfig.get(null);
        if (config != null && (Integer) rateLimit.invoke(config) <= 0) return false;
        Map<UUID, Object> map = (Map<UUID, Object>) rates.get(null);
        Object limiter = map.get(player.getUUID());
        if (limiter == null) {
            limiter = rateLimiter.newInstance();
            map.put(player.getUUID(), limiter);
        }
        return (Boolean) checkExceeded.invoke(limiter);
    }

    /** Ping Wheel's server set its default channel to {@code DISABLED} (0.1.139: the circle then leaves pings to it). */
    private static boolean defaultChannelDisabled() {
        if (defaultChannelMode == null || serverConfig == null) return false;
        try {
            Object mode = defaultChannelMode.invoke(serverConfig.get(null));
            return mode instanceof Enum<?> e && "DISABLED".equals(e.name());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Each player's channel as Ping Wheel's server holds it (a player in the default channel has no entry). */
    @SuppressWarnings("unchecked")
    private static Map<UUID, String> channelMap() {
        try {
            Map<UUID, String> map = (Map<UUID, String>) channels.get(null);
            return map == null ? Map.of() : map;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Map.of();
        }
    }

    /** The channel a player's client listens on, as Ping Wheel's server knows it ("" for the default). */
    @SuppressWarnings("unchecked")
    private static String channelOf(ServerPlayer player) {
        try {
            String c = ((HashMap<UUID, String>) channels.get(null)).get(player.getUUID());
            return c == null ? "" : c;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    /** Ping Wheel keeps each sender's channel from their pings: so does Camafy for the pings it delivers. */
    @SuppressWarnings("unchecked")
    private static void keepChannel(ServerPlayer sender, String own) {
        try {
            HashMap<UUID, String> map = (HashMap<UUID, String>) channels.get(null);
            if (own.isEmpty()) map.remove(sender.getUUID());
            else map.put(sender.getUUID(), own);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // the channel stays as Ping Wheel last had it
        }
    }

    // ------------------------------------------------------- a ping from the server

    /**
     * Makes a ping appear for each of {@code viewers}, as a ping of Ping Wheel's: on {@code entity} when given (it follows
     * it on clients that see it), else at {@code place}, in {@code level}. {@code author} is the player shown as having
     * made it, or null for none. Returns how many players it was sent to (0 without Ping Wheel).
     */
    public static int show(Collection<ServerPlayer> viewers, ServerLevel level, Vec3 place, @Nullable Entity entity, @Nullable ServerPlayer author) {
        if (!available() || viewers.isEmpty() || level == null) return 0;
        Vec3 at = entity != null ? entity.position() : place;
        if (at == null || !Double.isFinite(at.x) || !Double.isFinite(at.y) || !Double.isFinite(at.z)) return 0;
        int dim = level.dimension().location().hashCode();
        int seq = serverSequence++;
        UUID by = author == null ? SERVER_AUTHOR : author.getUUID();
        int sent = 0;
        try {
            for (ServerPlayer p : viewers) {
                if (p == null || p.hasDisconnected()) continue;
                sendToClient.invoke(network, toClient.newInstance(channelOf(p), at, entity == null ? null : entity.getUUID(), seq, dim, by), p);
                sent++;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            works = false;
            Camafy.LOGGER.warn("[Camafy] Ping Wheel refused a ping from the server ({}): server pings are off from now on", e.toString());
        }
        return sent;
    }
}
