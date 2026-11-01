package net.camacraft.camafy.compat.vs;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Joints between Valkyrien Skies ships, and between a ship and the ground: glue. A
 * {@link #glue glued} ship is held to the other body exactly as the two are now, position and
 * turn, at one point, by a fixed joint in VS's own physics solver, until the pull on it passes a
 * break force, it is dragged apart, a ship leaves the physics world, or its owner
 * {@linkplain ShipJoint#remove() removes} it.
 *
 * <pre>{@code
 * ShipJoint glue = ShipJoints.glue(level, ship.id(), ShipJoints.GROUND, contactPoint,
 *         ShipJoints.Settings.breakingAt(200_000));
 * ...
 * if (!glue.isValid()) { ... glue.state(), glue.endReason() ... }
 * }</pre>
 *
 * <h2>What VS offers (2.4.11)</h2>
 * Joints live in VS's physics world (fixed, distance, revolute, spherical, prismatic, gear, rack,
 * D6), made through the game-to-physics adapter of each dimension, which hands them to the
 * physics thread at its next step and reports the id back there. Clockwork's bearings and VS's
 * own test hinge use the same route. The ground is "no ship": its anchor is in world space. A
 * ship's anchor is in its ship (shipyard) space. D6 joints are the only kind VS's classic Krunch
 * backend lacks; this class makes only fixed joints, which work on all three backends.
 *
 * <p><b>No forces from VS.</b> VS reports neither the force a joint carries nor when its physics
 * breaks one (PhysX keeps a list of broken joints that nothing in VS reads), and its backends
 * differ: the classic one honours a joint's compliance (it gives by compliance x force) but not a
 * break force, PhysX the break force but not compliance, Jolt neither. And a joint's own force
 * wouldn't do anyway: beside a resting contact the solver hands it an arbitrary share of the
 * ship's weight. So Camafy measures each joint itself, and a joint holds whatever it held when
 * it set; what tears it is the CHANGE of the pull on it since then:
 * <ul>
 *   <li>on the physics thread every step, how far its two anchors have been dragged apart
 *   ({@link ShipJoint#stretch()}) and how far the bodies have turned against each other
 *   ({@link ShipJoint#twist()}): past the {@link Settings} tear limits it has let go;</li>
 *   <li>the pull ({@link ShipJoint#load()}): on the classic backend from the joint's stretch and
 *   compliance, every step; on PhysX and Jolt the joint is let go of for one physics step twice a
 *   second (every 10 ticks) and joined again at its original anchors, and how fast the anchors
 *   start to part in that step, times the pair's effective mass there, is the force that would
 *   part them, whatever else (contacts, friction, weight, engines) acts on the two. Its first
 *   reading, or on the classic backend its average over the steps after it settled, is what it
 *   holds when it set. When the pull has changed by more than {@link Settings#breakForce} it tears.
 *   A raft glued where it rests and pushed sideways reads the push;</li>
 *   <li>on PhysX a sudden blow between two looks (a ship ramming a glued one) also tears it at
 *   once: the engine gets the break force plus the weight the joint may be holding as its own
 *   break force, once the joint has settled. On Jolt that waits for the next look.</li>
 * </ul>
 * A joint that tore is taken out of VS: {@link ShipJoint.State#TORN}, with the reason in
 * {@link ShipJoint#endReason()}.
 *
 * <h2>Lifetime</h2>
 * Joints are not saved: VS removes every joint of a ship it takes out of the physics world
 * (unloaded, deleted, disassembled), and a joint made here is never written to the world. A mod
 * that wants glue to survive keeps its own record and glues again when both bodies are loaded
 * (Full Stop's honey glue does). Everything is forgotten when the server stops.
 *
 * <p>Server thread only. Without VS (or once VS broke underneath Camafy) {@link #glue} returns
 * null and nothing else happens.
 *
 * @since 0.1.10
 */
public final class ShipJoints {
    /** The ground (the world itself), as the other body of {@link #glue}. */
    public static final long GROUND = ShipRef.NO_ID;

    private ShipJoints() {}

    /**
     * How a joint may end.
     *
     * @param breakForce   newtons: the joint tears when the pull on it has changed by more than this
     *                     since it set (see the class doc for how each backend knows).
     *                     {@code Double.POSITIVE_INFINITY}: never by pulling.
     * @param breakTorque  newton-metres: likewise for twisting the two bodies against each other.
     * @param tearDistance metres: the joint also tears when its two anchors are dragged this far
     *                     apart, whatever the load reads (a joint that far apart isn't holding; on
     *                     PhysX this is how Camafy sees the engine broke it).
     * @param tearAngle    radians: likewise for the two bodies turned against each other.
     */
    public record Settings(double breakForce, double breakTorque, double tearDistance, double tearAngle) {
        /** Anchors 0.25 m apart, or 0.35 rad (20°) turned, and it has let go. */
        public static final double DEFAULT_TEAR_DISTANCE = 0.25;
        public static final double DEFAULT_TEAR_ANGLE = 0.35;
        /** {@link #breakingAt}: the torque that breaks it is the force at this lever, metres. */
        public static final double DEFAULT_TORQUE_ARM = 1.0;

        public Settings {
            if (!(breakForce > 0.0)) throw new IllegalArgumentException("breakForce must be positive: " + breakForce);
            if (!(breakTorque > 0.0)) throw new IllegalArgumentException("breakTorque must be positive: " + breakTorque);
            if (!(tearDistance > 0.0)) throw new IllegalArgumentException("tearDistance must be positive: " + tearDistance);
            if (!(tearAngle > 0.0)) throw new IllegalArgumentException("tearAngle must be positive: " + tearAngle);
        }

        /** Tears only when dragged apart. */
        public static Settings unbreakable() {
            return new Settings(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, DEFAULT_TEAR_DISTANCE, DEFAULT_TEAR_ANGLE);
        }

        /**
         * Tears at {@code newtons} of pull beyond what it held when it set (or that force at a 1 m
         * lever of twist), or when dragged apart.
         */
        public static Settings breakingAt(double newtons) {
            return new Settings(newtons, newtons * DEFAULT_TORQUE_ARM, DEFAULT_TEAR_DISTANCE, DEFAULT_TEAR_ANGLE);
        }
    }

    /** Whether joints work in this session (VS present, and Camafy's joint support not switched off). */
    public static boolean available() {
        return VsSupport.ready(VsSupport.JOINTS) != null;
    }

    /**
     * Glues ship {@code ship} to {@code other} (another ship, or {@link #GROUND}) at a world
     * point, holding the two as they are right now. Both must be loaded server ships in
     * {@code level}'s dimension; the ground is {@code level}'s own world.
     *
     * @return the joint (pending until VS's next physics step), or null when it can't be made
     * (VS absent, a ship not loaded, the two the same ship, a non-finite point)
     */
    @Nullable
    public static ShipJoint glue(ServerLevel level, long ship, long other, Vec3 worldPoint, Settings settings) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(worldPoint, "worldPoint");
        Objects.requireNonNull(settings, "settings");
        if (ship == GROUND || ship == other || !finite(worldPoint)) return null;
        VsBackend b = VsSupport.ready(VsSupport.JOINTS);
        if (b == null) return null;
        VsBackend.JointHandle handle;
        Vec3[] anchors = new Vec3[2];
        try {
            handle = b.glue(level, ship, other, worldPoint, settings, anchors);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.JOINTS, t);
            return null;
        }
        if (handle == null) return null;
        ShipJoint joint = new ShipJoint(handle, ship, other, anchors[0], anchors[1], settings);
        handle.bind(joint);
        return joint;
    }

    /** The live (pending or active) joints on a ship, whichever end it is. */
    public static List<ShipJoint> of(ServerLevel level, long ship) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.JOINTS);
        if (b == null) return List.of();
        try {
            return b.jointsOf(level, ship);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.JOINTS, t);
            return List.of();
        }
    }

    static void remove(ShipJoint joint) {
        VsBackend b = VsSupport.ready(VsSupport.JOINTS);
        if (b == null) return;
        try {
            b.removeJoint(joint.handle());
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.JOINTS, t);
        }
    }

    /**
     * Server tick end: joints VS made become active, torn and dropped ones end. Registered by
     * {@link CamafyVs}; costs a volatile read while no joint exists.
     */
    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!net.camacraft.camafy.tick.TickRates.of(event.getServer()).runsNormally()) return; // frozen (/tick)
        VsBackend b = VsSupport.ready(VsSupport.JOINTS);
        if (b == null) return;
        try {
            b.tickJoints(event.getServer());
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.JOINTS, t);
        }
    }

    /**
     * Server tick start: the scaled-ship fixes' hull boxes and the contact governor's collision listening (both in
     * the backend). Registered by {@link CamafyVs}; lives here beside the joints' tick, the other per-tick upkeep.
     */
    static void onShipSafetyTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        VsBackend b = VsSupport.ready(VsSupport.SHIP_SAFETY);
        if (b == null) return;
        try {
            b.tickShipSafety(event.getServer());
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.SHIP_SAFETY, t);
        }
    }

    static void onServerStopped(ServerStoppedEvent event) {
        VsBackend b = VsSupport.ready(VsSupport.JOINTS);
        if (b == null) return;
        try {
            b.clearJoints();
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.JOINTS, t);
        }
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
