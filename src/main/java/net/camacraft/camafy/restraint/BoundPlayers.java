package net.camacraft.camafy.restraint;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Players whose hands are bound (0.1.158; library code, inert until a mod binds someone: CamaCraft Essentials'
 * handcuffs). The server says who is bound, how (hands behind the back or in front) and, optionally, who leads them on a
 * chain of what length; every client with Camafy learns it over {@code camafy:bound} (clientbound, optional) and
 * <ul>
 *   <li>draws the bound player with their hands held together behind or in front of them, and the chain to whoever leads
 *       them;</li>
 *   <li>on the bound player's own client: no attack, swing, use, pick, drop or hand swap (the keys do nothing, Better
 *       Combat's and every other mod's attacks that start from them included), no first-person hands, no sprint (so no
 *       swimming stroke either), no climbing up a ladder or vine unless the chain pulls them up
 *       ({@link #MAY_CLIMB}, {@link #MAY_SPRINT} let them), and while led, a chain's pull: past its length the player is
 *       drawn toward the hand that holds it, as a lead draws a mob, hopping onto a step in the way.</li>
 * </ul>
 * The pull is the bound client's own movement, so nothing is sent per tick; while it may be pulling, the server claims
 * the player's {@code MOTION} for {@link #OWNER} with Camafy's physics ownership, so movement checks (CamaCraft Lookout)
 * judge nothing of it, and a pull never acts while another mod holds the player's motion. What the binding means for
 * the server (no attacks, no containers, a time limit) is the binding mod's own. Nothing is saved: a player who logs out
 * is let go. {@code -Dcamafy.boundPlayers=false} leaves the mixins out (no pose, no limits; the pull and the chain stay).
 * Server thread for the server side, render thread for the client side.
 */
public final class BoundPlayers {
    public static final ResourceLocation OWNER = Camafy.id("bound_players");
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("bound"), "1");

    /** Where the hands are held. */
    public enum Hands {
        BEHIND, FRONT;

        static Hands of(int ordinal) {
            return ordinal == 1 ? FRONT : BEHIND;
        }
    }

    /**
     * Items a bound player may still use (their use key works while one is in a hand, with no swing): a lock pick for
     * handcuffs. Tags reach every client from the server, so a server-only mod fills it.
     */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> USABLE =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, Camafy.id("bound_usable"));
    /** The bound player may still climb ladders and vines by themselves. */
    public static final int MAY_CLIMB = 1;
    /** The bound player may still sprint (and so swim). */
    public static final int MAY_SPRINT = 2;

    /** The shortest and longest chain. */
    public static final double MIN_LENGTH = 1.0, MAX_LENGTH = 16.0;

    /**
     * One bound player: the hands, the flags, and who leads them ({@code holder} null: nobody; {@code holderId} the
     * holder's entity id in the bound player's level when it was sent, a hint the client checks against the UUID).
     */
    public record Binding(Hands hands, int flags, @Nullable UUID holder, int holderId, float length) {
        public boolean led() {
            return holder != null;
        }

        public boolean may(int flag) {
            return (flags & flag) != 0;
        }
    }

    private static final Map<UUID, Binding> SERVER = new ConcurrentHashMap<>();
    private static final Map<UUID, Binding> CLIENT = new ConcurrentHashMap<>();
    private static boolean registered;

    private BoundPlayers() {}

    /** Called once from Camafy's constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(Sync.class, Sync::encode, Sync::decode, Sync::handle);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || SERVER.isEmpty() || !NET.hasChannel(p)) return;
            SERVER.forEach((id, b) -> NET.toPlayer(p, Sync.of(id, b)));
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                free(p);
                // whoever this player led is no longer led
                for (Map.Entry<UUID, Binding> en : SERVER.entrySet()) {
                    if (p.getUUID().equals(en.getValue().holder())) {
                        ServerPlayer bound = p.server.getPlayerList().getPlayer(en.getKey());
                        if (bound != null) lead(bound, null, en.getValue().length());
                    }
                }
            }
        });
        // a new entity id after a respawn or a change of world: sent again with the new hint
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> resendFor(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> resendFor(e.getEntity()));
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && !SERVER.isEmpty() && e.getServer() != null) serverTick(e.getServer());
        });
        forge.addListener((ServerStoppedEvent e) -> SERVER.clear());
    }

    // ------------------------------------------------------------------------------------------------ server

    /** Binds {@code player}'s hands ({@code flags}: {@link #MAY_CLIMB}, {@link #MAY_SPRINT}); keeps a lead they had. */
    public static void bind(ServerPlayer player, Hands hands, int flags) {
        Binding old = SERVER.get(player.getUUID());
        Binding b = old == null ? new Binding(hands, flags, null, -1, 3.0f) : new Binding(hands, flags, old.holder(), old.holderId(), old.length());
        put(player, b);
        if (player.isSprinting() && (flags & MAY_SPRINT) == 0) player.setSprinting(false);
    }

    /**
     * {@code holder} leads the bound {@code player} on a chain {@code length} blocks long ({@link #MIN_LENGTH} to
     * {@link #MAX_LENGTH}); null lets go. Nothing for a player who isn't bound.
     */
    public static void lead(ServerPlayer player, @Nullable Entity holder, double length) {
        Binding b = SERVER.get(player.getUUID());
        if (b == null) return;
        float len = (float) Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, Double.isFinite(length) ? length : 3.0));
        Binding next = holder == null || holder == player
                ? new Binding(b.hands(), b.flags(), null, -1, len)
                : new Binding(b.hands(), b.flags(), holder.getUUID(), holder.getId(), len);
        put(player, next);
        if (holder == null) PhysicsOwnership.release(player, OWNER);
    }

    /** Unbinds {@code player} (nothing when they weren't bound). */
    public static void free(ServerPlayer player) {
        if (SERVER.remove(player.getUUID()) == null) return;
        PhysicsOwnership.release(player, OWNER);
        broadcast(player.server, new Sync(player.getUUID(), false, Hands.BEHIND, 0, null, -1, 0f));
    }

    /** The binding of {@code player}, on either side (the server's own, or what a client was sent), or null. */
    @Nullable
    public static Binding of(@Nullable Entity player) {
        if (!(player instanceof Player)) return null;
        Map<UUID, Binding> map = player.level().isClientSide() ? CLIENT : SERVER;
        return map.isEmpty() ? null : map.get(player.getUUID());
    }

    /** Whether anyone is bound on either side (a fast path for per-entity code). */
    public static boolean anyBound() {
        return !SERVER.isEmpty() || !CLIENT.isEmpty();
    }

    /** Whether {@code entity} is a bound player, on either side. Cheap when nobody is bound. */
    public static boolean isBound(@Nullable Entity entity) {
        return of(entity) != null;
    }

    /**
     * Whether a bound {@code player} may go up a ladder or vine now: they may climb, or the chain's other end is above
     * them (it pulls them up). True for a player who isn't bound.
     */
    public static boolean mayClimb(Player player) {
        Binding b = of(player);
        if (b == null || b.may(MAY_CLIMB)) return true;
        Entity holder = holder(player, b);
        return holder != null && holder.getY() > player.getY() + 0.75;
    }

    /** The entity at the chain's other end, as this side sees it, or null. */
    @Nullable
    public static Entity holder(Player player, Binding b) {
        if (b.holder() == null) return null;
        Level level = player.level();
        Entity byId = b.holderId() >= 0 ? level.getEntity(b.holderId()) : null;
        if (byId != null && b.holder().equals(byId.getUUID())) return byId;
        return level.getPlayerByUUID(b.holder());
    }

    /** Everyone bound here (server side; tests and listings). */
    public static Map<UUID, Binding> all() {
        return Map.copyOf(SERVER);
    }

    private static void put(ServerPlayer player, Binding b) {
        Binding old = SERVER.put(player.getUUID(), b);
        if (b.equals(old)) return;
        broadcast(player.server, Sync.of(player.getUUID(), b));
    }

    private static void resendFor(Player entity) {
        if (!(entity instanceof ServerPlayer p) || SERVER.isEmpty()) return;
        Binding own = SERVER.get(p.getUUID());
        if (own != null) broadcast(p.server, Sync.of(p.getUUID(), own));
        for (Map.Entry<UUID, Binding> en : SERVER.entrySet()) {
            Binding b = en.getValue();
            if (!p.getUUID().equals(b.holder())) continue;
            Binding next = new Binding(b.hands(), b.flags(), b.holder(), p.getId(), b.length());
            SERVER.put(en.getKey(), next);
            broadcast(p.server, Sync.of(en.getKey(), next));
        }
    }

    /** While a led player may be pulled (the chain within a block of taut), their motion is claimed for movement checks. */
    private static void serverTick(MinecraftServer server) {
        if (server.getTickCount() % 5 != 0) return;
        for (Map.Entry<UUID, Binding> en : SERVER.entrySet()) {
            Binding b = en.getValue();
            if (!b.led()) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null) continue;
            Entity holder = holder(p, b);
            if (holder == null || holder.level() != p.level()) continue;
            Vec3 a = Ships.toWorld(p.level(), p.position());
            Vec3 h = Ships.toWorld(p.level(), holder.position());
            if (a.distanceToSqr(h) >= sq(Math.max(0.0, b.length() - 1.0))) {
                PhysicsOwnership.claim(p, OWNER, PhysicsAspect.bits(PhysicsAspect.MOTION), 30);
            }
        }
    }

    private static double sq(double v) {
        return v * v;
    }

    private static void broadcast(@Nullable MinecraftServer server, Sync message) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (NET.hasChannel(p)) NET.toPlayer(p, message);
    }

    // ------------------------------------------------------------------------------------------------ client

    /** Client side: the connection ended. */
    public static void clearClient() {
        CLIENT.clear();
    }

    /** Client side: whether anyone is bound (a fast path for per-frame code). */
    public static boolean anyOnClient() {
        return !CLIENT.isEmpty();
    }

    /** Client side: every binding the server sent. */
    public static Map<UUID, Binding> onClient() {
        return CLIENT;
    }

    /** One player bound ({@code bound}) or let go. */
    public record Sync(UUID player, boolean bound, Hands hands, int flags, @Nullable UUID holder, int holderId, float length) {
        static Sync of(UUID player, Binding b) {
            return new Sync(player, true, b.hands(), b.flags(), b.holder(), b.holderId(), b.length());
        }

        static void encode(Sync m, FriendlyByteBuf buf) {
            buf.writeUUID(m.player);
            buf.writeBoolean(m.bound);
            buf.writeByte(m.hands.ordinal());
            buf.writeVarInt(m.flags);
            buf.writeBoolean(m.holder != null);
            if (m.holder != null) buf.writeUUID(m.holder);
            buf.writeVarInt(m.holderId + 1);
            buf.writeFloat(m.length);
        }

        static Sync decode(FriendlyByteBuf buf) {
            UUID player = buf.readUUID();
            boolean bound = buf.readBoolean();
            Hands hands = Hands.of(buf.readByte());
            int flags = buf.readVarInt();
            UUID holder = buf.readBoolean() ? buf.readUUID() : null;
            int holderId = buf.readVarInt() - 1;
            float length = buf.readFloat();
            if (!Float.isFinite(length)) length = 3.0f;
            length = (float) Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, length));
            return new Sync(player, bound, hands, flags, holder, holderId, length);
        }

        static void handle(Sync m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> {
                if (m.bound) CLIENT.put(m.player, new Binding(m.hands, m.flags, m.holder, m.holderId, m.length));
                else CLIENT.remove(m.player);
            });
        }
    }
}
