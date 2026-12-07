package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.compat.vs.impl.ShipRiders;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What stands on a ship VS Genesis 0.7 moves between a planet and space arrives on its deck (patch {@code genesis_riders},
 * 0.1.143).
 *
 * <p><b>Why:</b> Genesis moves a travelling ship through VS's teleport, which VS applies a tick or more later, and in the
 * same call puts every entity near the ship into the new world at its offset from where the ship will stand (a seated one
 * keeps its seat: it lives in the shipyard). A player standing on the deck was put down right, but VS was still carrying
 * them with the ship ({@code EntityDragger}: an entity that stood on a ship is moved by the ship's step, this tick's pose
 * over last tick's, for 25 ticks after). When the ship's pose then jumped from one world's coordinates and scale to the
 * other's, that step was the whole distance between the worlds: the player was thrown thousands of blocks from where the
 * ship came down, or into the ground, and so was anyone else on the deck, each by their own offset.
 *
 * <p><b>How:</b> for an entity VS is carrying with one of the travel's ships ({@link ShipRiders#carriedBy}), its place is
 * taken in the ship's own space (last tick's pose, the one it was carried by), the carry is ended before anything jumps
 * ({@link ShipRiders#stopCarrying}), and Genesis' own teleport of the entity and its passengers is run once with the place
 * that point will have when the ship stands where Genesis sends it ({@link ShipRiders#predictedWorld}: Genesis' new
 * position and rotation for that ship, {@link Celestials#spaceScale the new world's scale}). Then, each tick until the ship
 * has arrived ({@link ShipRiders#arrived}: in the new world for a whole tick), the rider waits; on arrival it is set down on
 * its spot if the ship did not come exactly where it was told (a snap, logged), given the ship's velocity, and VS is told
 * to carry it with that ship again, so the deck moves it from the first tick. A rider whose ship never shows up within
 * {@link #TIMEOUT} ticks stays where Genesis put it. Several players on one ship each arrive at their own spot; nothing
 * is teleported twice except that snap. {@code -Dcamafy.genesisRiders=false} forces it off for a run;
 * {@code -Dcamafy.debugGenesisRiders=true} logs each rider.
 */
public final class GenesisRiders {
    public static final String PATCH = "genesis_riders";
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.genesisRiders"));
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugGenesisRiders");
    /** Ticks a rider waits for its ship before it is left where Genesis put it. */
    private static final int TIMEOUT = 100;
    /** A rider further than this from its spot on the arrived ship is set down on it. */
    private static final double SNAP = 0.05;

    /** Where Genesis sends one ship of the travel under way. */
    private record Arrival(Vector3d newPos, Quaterniond rotation) {
    }

    /** A rider Genesis has moved whose ship has yet to arrive in {@code level}. */
    private record Pending(Entity rider, long shipId, Vector3d local, ServerLevel level, long since) {
    }

    /** The answer for the entity teleport Genesis asked for: the rider moved by Camafy (null: Genesis made no copy). */
    public record Placed(@Nullable Entity moved) {
    }

    /** The travel's ships and where each goes (the server thread's current travel). */
    private static final ThreadLocal<Map<Long, Arrival>> TRAVEL = ThreadLocal.withInitial(HashMap::new);
    /** Set while Camafy runs Genesis' entity teleport itself, so the hook lets it through. */
    private static final ThreadLocal<Boolean> PLACING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** Server thread only. */
    private static final List<Pending> PENDING = new ArrayList<>();
    private static volatile Method teleport, newPos, rotation;
    private static volatile boolean broken;
    private static volatile int placed, arrivedCount, snapped, givenUp;
    private static volatile double lastSnap;

    private GenesisRiders() {
    }

    public static boolean enabled() {
        return !FORCED_OFF && !broken && Patches.isOn(PATCH) && Ships.available();
    }

    /** One ship of the travel, with Genesis' {@code TeleportData} for it (mixin.genesis.GenesisShipTravelMixin). */
    static void shipTravels(long shipId, @Nullable Object data) {
        if (data == null || !enabled()) return;
        try {
            Method p = newPos, r = rotation;
            if (p == null) {
                p = data.getClass().getMethod("newPos");
                r = data.getClass().getMethod("rotation");
                newPos = p;
                rotation = r;
            }
            Object pos = p.invoke(data), rot = r.invoke(data);
            if (pos instanceof Vector3dc v && rot instanceof Quaterniondc q) TRAVEL.get().put(shipId, new Arrival(new Vector3d(v), new Quaterniond(q)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] VS Genesis' travel data can't be read; riders are left to Genesis: {}", e.toString());
        }
    }

    static void travelEnds() {
        TRAVEL.get().clear();
    }

    /**
     * Genesis is about to move {@code root} (and its passengers) into {@code newLevel} at {@code genesisPos}: when VS is
     * carrying it with one of the travel's ships, Camafy moves it instead and answers with the result; null otherwise.
     * From mixin.genesis.GenesisEntityTravelMixin, before Camafy's own travel bookkeeping.
     */
    @Nullable
    public static Placed place(Entity root, ServerLevel newLevel, Vec3 genesisPos, Quaterniondc travelRotation) {
        if (PLACING.get() || !enabled() || !(root.level() instanceof ServerLevel from)) return null;
        Map<Long, Arrival> travel = TRAVEL.get();
        if (travel.isEmpty()) return null;
        long shipId = ShipRiders.carriedBy(root);
        Arrival arrival = shipId == Long.MIN_VALUE ? null : travel.get(shipId);
        if (arrival == null) return null;
        Object ship = ShipRiders.ship(from, shipId);
        if (ship == null) return null;
        Method t = teleport;
        try {
            if (t == null) {
                t = Class.forName("shipwrights.genesis.teleportation.impl.EntityTeleporter").getMethod("teleportEntityAndPassengers",
                        Entity.class, ServerLevel.class, Vec3.class, Quaterniondc.class);
                teleport = t;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] VS Genesis' entity teleporter can't be called; riders are left to Genesis: {}", e.toString());
            return null;
        }
        Vector3d local = ShipRiders.localOf(ship, root.position());
        Vector3d where = ShipRiders.predictedWorld(ship, local, arrival.newPos(), arrival.rotation(), Celestials.spaceScale(newLevel));
        if (!where.isFinite()) return null;
        // the carry would throw the rider by the ship's jump between the worlds: end it before anything moves
        ShipRiders.stopCarrying(root);
        Entity moved;
        PLACING.set(Boolean.TRUE);
        try {
            moved = (Entity) t.invoke(null, root, newLevel, new Vec3(where.x, where.y, where.z), travelRotation);
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] VS Genesis' entity teleporter failed for a rider; riders are left to Genesis from now on: {}", e.toString());
            return null;
        } finally {
            PLACING.set(Boolean.FALSE);
        }
        if (moved != null) {
            PENDING.add(new Pending(moved, shipId, local, newLevel, newLevel.getGameTime()));
            placed++;
        }
        if (DEBUG) Camafy.LOGGER.info("[Camafy] Genesis rider {} of ship {}: deck point {} -> {} in {} (Genesis would have put it at {})",
                root.getName().getString(), shipId, fmt(local), fmt(where), newLevel.dimension().location(), genesisPos);
        return new Placed(moved);
    }

    /** The end of each server tick: riders set down on their ships as they arrive. */
    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            Entity rider = p.rider();
            if (rider.isRemoved() || rider.level() != p.level()) {
                it.remove();
                continue;
            }
            Object ship = ShipRiders.ship(p.level(), p.shipId());
            if (ship == null || !ShipRiders.arrived(ship, p.level())) {
                if (p.level().getGameTime() - p.since() > TIMEOUT) {
                    givenUp++;
                    Camafy.LOGGER.warn("[Camafy] ship {} never arrived in {}: {} stays where Genesis put it", p.shipId(),
                            p.level().dimension().location(), rider.getName().getString());
                    it.remove();
                }
                continue;
            }
            Vector3d want = ShipRiders.worldOf(ship, p.local());
            double off = want.isFinite() ? rider.position().distanceTo(new Vec3(want.x, want.y, want.z)) : 0.0;
            if (off > SNAP) {
                // a player's own client decides its position: the move goes through its connection
                if (rider instanceof ServerPlayer player) player.teleportTo(player.serverLevel(), want.x, want.y, want.z, player.getYRot(), player.getXRot());
                else rider.teleportTo(want.x, want.y, want.z);
                snapped++;
                lastSnap = off;
            }
            Vec3 v = ShipRiders.velocity(ship).scale(0.05);
            rider.setDeltaMovement(v);
            rider.hurtMarked = true;
            if (rider instanceof ServerPlayer player) player.connection.send(new ClientboundSetEntityMotionPacket(player));
            ShipRiders.carry(rider, p.shipId());
            arrivedCount++;
            if (DEBUG) Camafy.LOGGER.info("[Camafy] Genesis rider {} on ship {} after {} ticks, {} off its spot{}", rider.getName().getString(),
                    p.shipId(), p.level().getGameTime() - p.since(), String.format(Locale.ROOT, "%.3f", off), off > SNAP ? " (set down on it)" : "");
            it.remove();
        }
    }

    static void init(net.minecraftforge.eventbus.api.IEventBus forge) {
        forge.addListener((net.minecraftforge.event.TickEvent.ServerTickEvent e) -> {
            if (e.phase == net.minecraftforge.event.TickEvent.Phase.END) tick(e.getServer());
        });
        forge.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> PENDING.clear());
    }

    /** Counts for a test: riders Camafy moved, riders set down on an arrived ship, snaps, the last snap's size, riders given up. */
    public static String stats() {
        return String.format(Locale.ROOT, "placed %d, arrived %d, snapped %d (last %.3f), givenUp %d, waiting %d", placed, arrivedCount, snapped,
                lastSnap, givenUp, PENDING.size());
    }

    public static int placedCount() {
        return placed;
    }

    public static int snappedCount() {
        return snapped;
    }

    public static double lastSnap() {
        return lastSnap;
    }

    private static String fmt(Vector3dc v) {
        return String.format(Locale.ROOT, "(%.2f %.2f %.2f)", v.x(), v.y(), v.z());
    }
}
