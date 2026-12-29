package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Getting out of a vehicle or up from a seat on a moving ship (patch {@code vs_getting_out}).
 *
 * <p>A tick after a player got out, the server sends its client the place it has now, in the world's coordinates. The
 * ship flies on while that is on its way, and the client sees every ship at another pose than the server does, so the
 * player came down beside the vehicle: up to a block off at 20 m/s and ten at 300 m/s, past the edge of a small deck. For
 * who gets up from a seat Valkyrien Skies guesses where the ship will be in two ticks and sends that at once: the player
 * came down that far ahead, in the air, and the ship left it behind. So the server names the ship and the place on it
 * first ({@link Place}, on {@code camafy:aboard}, optional on both sides), and the client works the world's coordinates out
 * from its own pose of that ship ({@code client.vs.AboardPlaceClient}). The server's own copy of the player goes on with
 * the ship too, from the tick the position is sent in: until the client says where it stands, it stayed behind in the air.
 *
 * <p>A position that sends a player aboard back to where the server has it (a move that was refused) is named the same way.
 *
 * @since 0.1.170
 */
public final class AboardPlace {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("aboard"), "1");
    public static final String PATCH = "vs_getting_out";
    /** {@code -Dcamafy.aboardTrace=true} logs what either side does with who gets out. */
    public static final boolean TRACE = Boolean.getBoolean("camafy.aboardTrace");
    private static final Logger LOG = LoggerFactory.getLogger("Camafy");

    /** How long after getting out a position sent may be the one that puts the player down (ticks): the vehicle's tracker sends it in its next one. */
    private static final int WITHIN = 5;
    /** Who gets out is put down this near its vehicle's edge (blocks); farther off, something else moved it. */
    private static final double BESIDE = 4.0;
    /** The server has who sits on a ship where the ship was a tick ago; Valkyrien Skies puts who gets up where it expects the ship in two. */
    private static final double BEHIND = 2.0, AHEAD = 3.0;
    /** Nobody has walked further than this from the spot it was put down on by the time the position is sent again (blocks). */
    private static final double WALKED = 0.5;
    /** Nobody sits further than this from the middle of their vehicle (blocks): a big contraption's edge. */
    private static final double SEAT = 32.0;
    /** A place this far from a ship's blocks (its own) is none of its deck's. */
    private static final double OFF_THE_SHIP = 4.0;

    /**
     * Got out at server tick {@code tick}, at most {@code reach} blocks from {@code from} in the space of {@code ship}: at
     * {@code spot}, once that is known. The vehicle {@code broke} under its rider: the game leaves the player where it was.
     */
    private record Left(ShipRef ship, Vec3 from, double reach, int tick, @Nullable Vec3 spot, boolean broke) {
        boolean beside(@Nullable Vec3 place) {
            return place != null && place.distanceToSqr(from) <= reach * reach;
        }

        /** The spot of the ship a position of the server's is meant for, or null where it is meant for another place. */
        @Nullable
        Vec3 spotOf(ServerPlayer player, Vec3 at) {
            if (player.level().dimension() != ship.dimension()) return null;
            Vec3 on = Ships.inShipyard(player.level(), at.x, at.y, at.z) ? at : spot != null && comesBy(at) ? spot : null;
            if (on == null) on = said(player, at);
            if (on == null) on = ship.toShip(at);
            return beside(on) ? on : null;
        }

        /**
         * The player's client has put it down and answered already, from its own pose of the ship: some ticks of its flight
         * behind this side's. The spot is the one it was told, or where it has walked to since: at high speed the place a client
         * names is off by what the ship flew between two of its poses. Null where the position isn't the client's.
         */
        @Nullable
        private Vec3 said(ServerPlayer player, Vec3 at) {
            if (!at.equals(player.position())) return null;
            Vec3 says = ShipEntities.reportedOnShip(player);
            Vec3 place = spot == null || says != null && says.distanceToSqr(spot) < WALKED * WALKED ? says : spot;
            // (its answer to the first position may be here before its word on which ship it stands)
            return place == null || ReachAboard.behind(player, ship, place) == null ? null : place;
        }

        /** Whether the ship had the spot at {@code at} a tick or two ago, or takes it there within the next ones. */
        private boolean comesBy(Vec3 at) {
            Vec3 now = ship.toWorld(spot), before = ship.toWorld(spot, ShipRef.Pose.PREV_TICK);
            if (now == null || before == null) return false;
            Vec3 step = now.subtract(before), off = at.subtract(now);
            double ticks = step.lengthSqr() < 1.0e-12 ? 0.0 : Math.max(-BEHIND, Math.min(AHEAD, off.dot(step) / step.lengthSqr()));
            return off.distanceToSqr(step.scale(ticks)) < 0.01;
        }

        Left at(Vec3 place) {
            return new Left(ship, from, reach, tick, place, false);
        }
    }

    /** A position sent with a spot of a ship, for when the game sends it again. */
    private record Sent(ShipRef ship, Vec3 spot, Vec3 at) {}

    // server thread only
    /** Who got out of a vehicle on a ship. */
    private static final Map<ServerPlayer, Left> LEFT = new WeakHashMap<>();
    /** Whom its ship takes along from this tick on. */
    private static final Map<ServerPlayer, Left> STEPPED_OFF = new WeakHashMap<>();
    private static final Map<ServerPlayer, Sent> SENT = new WeakHashMap<>();

    @Nullable
    private static volatile Consumer<Place> clientSink;

    private AboardPlace() {}

    /** Called once by Camafy's client half: what a client does with a place the server is about to send it to. */
    public static void setClientSink(Consumer<Place> sink) {
        clientSink = sink;
    }

    static void register() {
        NET.clientbound(Place.class, Place::encode, Place::decode, Place::handle);
    }

    static void onMount(EntityMountEvent event) {
        if (!(event.getEntityMounting() instanceof ServerPlayer player) || !Patches.isOn(PATCH)) return;
        forget(player);
        Entity vehicle = event.getEntityBeingMounted();
        if (event.isMounting() || vehicle == null) return;
        // what its client said before the ride: everybody else would see the player there until it says the next
        ShipEntities.setReportedOnShip(player, null);
        ShipRef seat = ShipEntities.mountedTo(player), ship = shipUnder(player, vehicle);
        if (ship == null) return;
        Vec3 at = vehicle.position();
        Vec3 from = Ships.inShipyard(player.level(), at.x, at.y, at.z) ? at : ship.toShip(at);
        if (from == null) return;
        // (a rider's own place, in the world, is from the last tick)
        Vec3 sat = ship.toShip(player.position(), ShipRef.Pose.PREV_TICK);
        double reach = 0.5 * vehicle.getBbWidth() + BESIDE + (sat == null ? 0.0 : Math.min(sat.distanceTo(from), SEAT));
        // a vehicle that broke: no position goes out, the player's own client puts it down (AboardPlaceClient)
        Vec3 spot = vehicle.isRemoved() ? putDownAt(ship, player, vehicle) : null;
        Left left = new Left(ship, from, reach, player.server.getTickCount(), spot, spot != null);
        LEFT.put(player, left);
        if (TRACE) LOG.info("[aboard] server tick {}: {} left {}, {}", left.tick, player.getScoreboardName(), vehicle, left);
        // (up from a seat the spot is known when the position goes out)
        if (seat == null || spot != null) STEPPED_OFF.put(player, left);
    }

    /** The ship whose seat or deck {@code vehicle} is on, while {@code rider} still rides it; null for none. Either side. */
    @Nullable
    public static ShipRef shipUnder(Entity rider, Entity vehicle) {
        ShipRef seat = ShipEntities.mountedTo(rider);
        return seat != null ? seat : ShipEntities.isCarried(vehicle) ? ShipEntities.standingOn(vehicle, 25) : null;
    }

    /** Where on {@code ship} (its own space) the game puts down who gets off {@code vehicle}. Either side. */
    @Nullable
    public static Vec3 putDownAt(ShipRef ship, LivingEntity rider, Entity vehicle) {
        Vec3 at = vehicle.getDismountLocationForPassenger(rider);
        return Ships.inShipyard(rider.level(), at.x, at.y, at.z) ? at : ship.toShip(at);
    }

    /** Server: nothing {@code player} was told about a ship counts any more: the next position is one of the world's. */
    static void forget(ServerPlayer player) {
        LEFT.remove(player);
        STEPPED_OFF.remove(player);
        SENT.remove(player);
    }

    /** Server: {@code player} is about to be put down here. Up from a seat that is a place among the ship's own blocks. */
    public static void puttingDown(ServerPlayer player, double x, double y, double z) {
        Left left = LEFT.get(player);
        if (left == null || !Ships.inShipyard(player.level(), x, y, z)) return;
        Vec3 place = new Vec3(x, y, z);
        if (left.beside(place)) LEFT.put(player, left.at(place));
    }

    /**
     * Server: a position is about to be sent to {@code player} (as teleport number {@code teleport}). What puts it down
     * beside the vehicle it got out of, and what sends it back to where it was before a refused move ({@code moveStart}),
     * is a spot of the ship; one that takes it anywhere else (a command, another mod) ends the matter.
     */
    public static void sending(ServerPlayer player, double x, double y, double z, Set<RelativeMovement> relative, int teleport,
                               @Nullable Vec3 moveStart) {
        if (!Patches.isOn(PATCH)) return;
        Vec3 at = new Vec3(x, y, z);
        Left left = LEFT.get(player);
        if (left != null && player.server.getTickCount() - left.tick > WITHIN) {
            LEFT.remove(player);
            left = null;
        }
        boolean whole = !relative.contains(RelativeMovement.X) && !relative.contains(RelativeMovement.Y) && !relative.contains(RelativeMovement.Z);
        if (left == null) {
            Sent again = SENT.get(player);
            if (whole && again != null && again.at.equals(at)) name(player, again.ship, again.spot, at, teleport);
            else if (whole) sendingBack(player, at, teleport, moveStart);
            return;
        }
        Vec3 spot = whole ? spotOf(player, left, at) : null;
        if (TRACE) LOG.info("[aboard] server tick {}: teleport {} to {}, spot {}; {}, sent {}, now {}, a tick ago {}", player.server.getTickCount(), teleport, at,
                spot, left, SENT.get(player), left.spot == null ? null : left.ship.toWorld(left.spot), left.spot == null ? null : left.ship.toWorld(left.spot, ShipRef.Pose.PREV_TICK));
        if (spot == null) {
            forget(player);
            return;
        }
        STEPPED_OFF.put(player, left.at(spot));
        name(player, left.ship, spot, at, teleport);
    }

    /** The spot a position means: the one it was sent with before, however far the ship has flown on since, or what {@link Left#spotOf} makes of it. */
    @Nullable
    private static Vec3 spotOf(ServerPlayer player, Left left, Vec3 at) {
        Sent sent = SENT.get(player);
        return sent != null && sent.ship.id() == left.ship.id() && sent.at.equals(at) ? sent.spot : left.spotOf(player, at);
    }

    private static void sendingBack(ServerPlayer player, Vec3 at, int teleport, @Nullable Vec3 moveStart) {
        SENT.remove(player);
        if (at.distanceToSqr(player.position()) > 1.0e-6 && (moveStart == null || at.distanceToSqr(moveStart) > 1.0e-6)) return;
        ShipRef ship = ShipEntities.isCarried(player) ? ShipEntities.standingOn(player, 25) : null;
        BoundingBox blocks = ship == null || Ships.inShipyard(player.level(), at.x, at.y, at.z) ? null : ship.shipyardBlocks();
        Vec3 spot = blocks == null ? null : ship.toShip(at);
        if (spot != null && AABB.of(blocks).inflate(OFF_THE_SHIP).contains(spot)) name(player, ship, spot, at, teleport);
    }

    private static void name(ServerPlayer player, ShipRef ship, Vec3 spot, Vec3 at, int teleport) {
        SENT.put(player, new Sent(ship, spot, at));
        ShipEntities.setReportedOnShip(player, spot); // (until its client says the next)
        if (NET.hasChannel(player)) NET.toPlayer(player, new Place(ship.id(), spot, teleport));
    }

    /** At the end of the tick, when the position is set and before Valkyrien Skies moves the bodies its ships carry. */
    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || STEPPED_OFF.isEmpty()) return;
        STEPPED_OFF.forEach((player, left) -> {
            Vec3 at = player.position();
            if (player.isRemoved() || player.isPassenger() || Ships.inShipyard(player.level(), at.x, at.y, at.z)) return;
            Vec3 spot = left.broke ? left.spot : spotOf(player, left, at), now = spot == null ? null : left.ship.toWorld(spot);
            if (TRACE) LOG.info("[aboard] server tick {} ends: at {}, spot {}, which is at {} now", player.server.getTickCount(), at, spot, now);
            if (now == null) return;
            if (now.distanceToSqr(at) > 1.0e-6) player.setPos(now); // (from where Valkyrien Skies expects the ship)
            ShipEntities.stepOff(player, left.ship);
        });
        STEPPED_OFF.clear();
    }

    /** The position sent next, as teleport number {@code teleport}, is {@code place} in the space of the ship {@code ship}. */
    public record Place(long ship, Vec3 place, int teleport) {
        static void encode(Place msg, FriendlyByteBuf buf) {
            buf.writeLong(msg.ship);
            buf.writeDouble(msg.place.x);
            buf.writeDouble(msg.place.y);
            buf.writeDouble(msg.place.z);
            buf.writeVarInt(msg.teleport);
        }

        static Place decode(FriendlyByteBuf buf) {
            return new Place(buf.readLong(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readVarInt());
        }

        static void handle(Place msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                if (!Double.isFinite(msg.place.x) || !Double.isFinite(msg.place.y) || !Double.isFinite(msg.place.z)) return;
                Consumer<Place> sink = clientSink;
                if (sink != null) sink.accept(msg);
            });
        }
    }
}
