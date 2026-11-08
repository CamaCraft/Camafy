package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Map;

/**
 * Motion through VS Genesis 0.7's travel between a planet and space ({@code genesis.travelKeepsMotion}).
 *
 * <p><b>Why:</b> Genesis turns a travelling ship so the planet it leaves (or reaches) is under it, by one rotation, and
 * turns the ship's velocity by it ({@code ShipCollector.collectConnected}), scaled by 1/16 into space (space's scale) and by
 * 2 down to a planet. The ship's spin it copied unturned: VS keeps angular velocity in world axes, so a ship turning
 * about its own up came out turning about whatever world axis that had been, tumbling. And the entities it moves with the
 * ship ({@code EntityTeleporter}) keep their own motion as it was: unturned, and at the planet's scale beside a ship now
 * at 1/16 of its speed (an item flying beside a raft climbing at 60 m/s came out at 58 m/s straight "up" in space,
 * leaving the raft at 15 times its speed). And what stood on the deck (VS drags it along, so it has next to no motion of
 * its own) came out at rest beside a ship moving on. And Genesis puts what it carries at its offset from the ship turned
 * but not scaled: space is 1/16, so a player 1.5 blocks above a raft's deck came out 1.5 space blocks from a raft now
 * 3/16 of a block across (4.8 measured for a standing player), and ships joined to it at their full distance (their
 * joints then pulling them in).
 *
 * <p><b>How:</b> after Genesis collects a travel ({@code mixin.genesis.GenesisShipSpinMixin}) every ship's spin is turned
 * by the travel's rotation, in place, before VS is given it. An entity Genesis moves ({@code
 * mixin.genesis.GenesisEntityTravelMixin}; not a passenger, whose vehicle carries it) gets back the motion it had, turned
 * and scaled as the ship's is; one whose own motion is under half the ship's (stood or lay on the deck, dragged by VS)
 * gets the ship's velocity in the new world. A player's client moves the player, so it is sent that motion. Every
 * carried entity's offset from where the ship arrives, and every joined ship's from the first ship, is scaled by the
 * travel's scale (1/16 out to space, 16 down to a planet; {@code mixin.genesis.GenesisEntityCollectMixin} and the
 * ships' in {@link #turnSpins}). {@code -Dcamafy.genesisTravelKeepsMotion=false} forces it off for a run.
 * Since 0.1.50.
 */
public final class GenesisTravelMotion {
    /** Genesis' own scale of a travelling ship's velocity: 1/16 out to space, 2 down to a planet. */
    static final double TO_SPACE = 0.0625, TO_PLANET = 2.0;

    private static final ThreadLocal<ArrayDeque<Vec3>> MOTIONS = ThreadLocal.withInitial(ArrayDeque::new);
    /** The travel's root ship: its velocity in the new world (m/s), as Genesis worked it out, or null. */
    private static final ThreadLocal<Vector3d> ROOT_VELOCITY = new ThreadLocal<>();
    /** The travel's scale of distances (new world's scale over the old one's: 1/16 out to space), or NaN outside a travel. */
    private static final ThreadLocal<Double> SCALE = ThreadLocal.withInitial(() -> Double.NaN);
    private static volatile Method velocity;
    /** {@code -Dcamafy.debugGenesisTravel=true}: a log line for every entity Genesis moves and what it was given. */
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugGenesisTravel");
    private static volatile Method omega;
    private static volatile boolean broken;

    private GenesisTravelMotion() {
    }

    /** {@code -Dcamafy.genesisTravelKeepsMotion=false} forces it off for a run (the harness's A/B). */
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.genesisTravelKeepsMotion"));

    public static boolean enabled() {
        return !FORCED_OFF && CamafyConfig.genesisTravelKeepsMotion();
    }

    /**
     * Every collected ship's spin turned by the travel's rotation (Genesis' {@code TeleportData}, by its accessors), and the
     * root ship's velocity in the new world kept for the entities that rode it.
     */
    public static void turnSpins(@Nullable Map<Long, ?> ships, long rootShipId, Quaterniondc rotation) {
        ROOT_VELOCITY.remove();
        // the travel's ships and rotation, for VMod's physgun holds on them at the travel's end (genesis.travelCarriesPhysgunHolds)
        if (ships != null && !ships.isEmpty()) {
            TRAVEL_SHIPS.set(new java.util.ArrayList<>(ships.keySet()));
            TRAVEL_ROTATION.set(new org.joml.Quaterniond(rotation));
        }
        if (ships == null || ships.isEmpty() || broken || !enabled()) return;
        try {
            scaleShipOffsets(ships, rootShipId);
            for (Map.Entry<Long, ?> e : ships.entrySet()) {
                Object data = e.getValue();
                Method m = omega;
                if (m == null) {
                    m = data.getClass().getMethod("omega");
                    omega = m;
                }
                double spin = 0.0;
                if (m.invoke(data) instanceof Vector3d w) {
                    rotation.transform(w);
                    spin = w.length();
                }
                Method v = velocity;
                if (v == null) {
                    v = data.getClass().getMethod("velocity");
                    velocity = v;
                }
                if (v.invoke(data) instanceof org.joml.Vector3dc vel) {
                    if (e.getKey() == rootShipId) ROOT_VELOCITY.set(new Vector3d(vel));
                    net.camacraft.camafy.compat.vs.ShipSpinWatch.travels(e.getKey(), vel.length(), spin);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] VS Genesis' travel data can't be read; ships' spin is left as Genesis has it: {}", e.toString());
        }
    }

    /** Genesis' travel begins (from {@code Celestials.travelStarts}): the scale of distances between the two worlds. */
    static void travelStarts(Level from, Level to) {
        SCALE.set(Celestials.spaceScale(to) / Celestials.spaceScale(from));
    }

    /** The joined ships' places: their offset from the first ship's new place, scaled (Genesis' {@code TeleportData.newPos}, in place). */
    private static void scaleShipOffsets(Map<Long, ?> ships, long rootShipId) throws ReflectiveOperationException {
        double scale = SCALE.get();
        if (ships.size() < 2 || Double.isNaN(scale) || scale == 1.0) return;
        Object root = ships.get(rootShipId);
        if (root == null) return;
        Method newPos = root.getClass().getMethod("newPos");
        Vector3d anchor = new Vector3d((Vector3d) newPos.invoke(root));
        for (Map.Entry<Long, ?> e : ships.entrySet()) {
            if (e.getKey() == rootShipId) continue;
            Vector3d p = (Vector3d) newPos.invoke(e.getValue());
            p.sub(anchor).mul(scale).add(anchor);
        }
    }

    /**
     * The places Genesis worked out for the entities it carries ({@code EntityCollector.collect}, a mutable map): each
     * one's offset from where the ship arrives scaled. Entities in the shipyard (a seat) stay where they are.
     */
    public static void scaleEntityOffsets(@Nullable Map<Entity, Vec3> entities, org.joml.Vector3dc arrival) {
        double scale = SCALE.get();
        if (entities == null || entities.isEmpty() || Double.isNaN(scale) || scale == 1.0 || broken || !enabled()) return;
        for (Map.Entry<Entity, Vec3> e : entities.entrySet()) {
            Vec3 p = e.getValue();
            if (p == null || net.camacraft.camafy.compat.vs.Ships.inShipyard(e.getKey().level(), p.x, p.y, p.z)) continue;
            e.setValue(new Vec3(arrival.x() + (p.x - arrival.x()) * scale, arrival.y() + (p.y - arrival.y()) * scale,
                    arrival.z() + (p.z - arrival.z()) * scale));
        }
    }

    /** Genesis starts moving {@code entity}: its motion, kept for {@link #entityMoved}. */
    public static void entityMoving(Entity entity) {
        if (DEBUG) Camafy.LOGGER.info("[Camafy] Genesis moves {} (motion {}, travel {})", entity, entity.getDeltaMovement(), Celestials.travellingToSpace());
        MOTIONS.get().push(entity.getDeltaMovement());
    }

    /**
     * Genesis moved an entity ({@code moved}: itself, or the copy made in the new world): its own motion back, turned and
     * scaled, or the ship's velocity when it was riding the deck.
     */
    public static void entityMoved(@Nullable Entity moved, Quaterniondc rotation) {
        Vec3 before = MOTIONS.get().poll();
        Boolean toSpace = Celestials.travellingToSpace();
        if (DEBUG) Camafy.LOGGER.info("[Camafy] Genesis moved {} (motion before {}, passenger {}, to space {}, ship {})", moved, before,
                moved != null && moved.isPassenger(), toSpace, ROOT_VELOCITY.get());
        if (before == null || moved == null || moved.isPassenger() || !enabled() || toSpace == null) return;
        double scale = toSpace ? TO_SPACE : TO_PLANET;
        Vector3d v = rotation.transform(new Vector3d(before.x, before.y, before.z)).mul(scale);
        Vector3d ship = ROOT_VELOCITY.get();
        // per tick in the new world; the ship's speed before the travel is its new speed over the scale
        if (ship != null && before.length() * 20 < 0.5 * ship.length() / scale) v.set(ship).div(20.0);
        moved.setDeltaMovement(v.x, v.y, v.z);
        moved.hurtMarked = true;
        if (moved instanceof ServerPlayer player) {
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
        }
    }

    static void travelEnds() {
        java.util.List<Long> ships = TRAVEL_SHIPS.get();
        org.joml.Quaterniond rotation = TRAVEL_ROTATION.get();
        if (ships != null && rotation != null && carriesPhysgunHolds()) {
            double scale = SCALE.get();
            net.camacraft.camafy.compat.vs.impl.VmodHolds.carry(ships, rotation, Double.isNaN(scale) ? 1.0 : scale);
        }
        TRAVEL_SHIPS.remove();
        TRAVEL_ROTATION.remove();
        MOTIONS.get().clear();
        ROOT_VELOCITY.remove();
        SCALE.remove();
    }

    /** The ships and rotation of the travel under way (Genesis' collected ships), for VMod's holds at its end. */
    private static final ThreadLocal<java.util.List<Long>> TRAVEL_SHIPS = new ThreadLocal<>();
    private static final ThreadLocal<org.joml.Quaterniond> TRAVEL_ROTATION = new ThreadLocal<>();

    /** {@code -Dcamafy.genesisTravelCarriesPhysgunHolds=false} forces it off for a run (read live, the harness's A/B). */
    static boolean carriesPhysgunHolds() {
        return !"false".equalsIgnoreCase(System.getProperty("camafy.genesisTravelCarriesPhysgunHolds"))
                && CamafyConfig.genesisTravelCarriesPhysgunHolds();
    }
}
