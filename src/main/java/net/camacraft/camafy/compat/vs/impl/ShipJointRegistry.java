package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipJoint;
import net.camacraft.camafy.compat.vs.ShipJoints;
import net.camacraft.camafy.compat.vs.VsBackend;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.PhysShip;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.core.api.world.PhysLevel;
import org.valkyrienskies.core.internal.joints.VSFixedJoint;
import org.valkyrienskies.core.internal.joints.VSJointAndId;
import org.valkyrienskies.core.internal.joints.VSJointMaxForceTorque;
import org.valkyrienskies.core.internal.joints.VSJointPose;
import org.valkyrienskies.mod.common.ValkyrienSkiesMod;
import org.valkyrienskies.mod.common.util.GameToPhysicsAdapter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Camafy's joints ({@code ShipJoints}) over VS 2.4.11's joint API. VS has no joint API in its
 * core <em>api</em> package: its joint classes ({@code VSFixedJoint}, {@code VSJointPose},
 * {@code VSJointMaxForceTorque}) live in core's {@code internal.joints} package, and joints are
 * made through the VS mod's {@code GameToPhysicsAdapter} of each dimension, the route VS's own
 * test hinge and Clockwork's bearings take. This class is the one place Camafy names those; the
 * facade guards it with its own switch ({@code VsSupport.JOINTS}), so a VS update that moves
 * them turns joints off and nothing else.
 *
 * <p><b>What VS does with a joint</b> (read from the 2.4.11 jar): the adapter queues it; at the
 * next physics step it goes into the physics world ({@code VsiPhysLevel.addJoint}), which refuses
 * one whose ship isn't in the physics world, and the adapter calls back with the new id (-1 when
 * refused) on the physics thread. A ship anchor is in its ship (shipyard) space, a null ship is
 * the ground with its anchor in world space. When a ship leaves the physics world VS removes all
 * of its joints. Joints are saved with the world only when marked so, and restored at load only
 * if both ships' voxels are loaded by then; Camafy never marks them. VS reads neither joint forces
 * nor the physics engine's broken-joint list.
 *
 * <p><b>How each backend holds and gives</b> (measured with a 4.5 t raft glued under its middle
 * and pulled at up to 400 kN, see Full Stop's glue tests):
 * <ul>
 *   <li>{@code KRUNCH_CLASSIC} honours the joint's compliance (m/N) exactly: the anchors part by
 *   {@code compliance x load} (and turn by {@code compliance x torque}), so the load is
 *   {@code stretch / compliance} (the raft hanging from it read 45.0 kN, its weight). It ignores
 *   the break force.</li>
 *   <li>{@code KRUNCH_PHYSX} ignores compliance (the joint never gave a micrometre at 400 kN) and
 *   honours the break force: a joint set to 100 kN let go between 95 and 115 kN. VS still lists
 *   it; Camafy sees the anchors part and takes it out.</li>
 *   <li>{@code KRUNCH_JOLT} does neither.</li>
 * </ul>
 * A joint beside a resting contact also takes a share of the weight the contact would carry
 * (joint and contact hold the same body in place, and the solver splits the load between them as
 * it likes: on the classic backend a honey raft glued where it rests read its whole weight), and on
 * the classic backend letting go of it drops the ship into its contact's slop for a step, which
 * reads as a pull too. So the pull that tears a joint is the CHANGE of its force since it set:
 * <ul>
 *   <li>classic: its force from its stretch and compliance every step, less its average over the
 *   {@link #BASELINE_STEPS} steps after {@link #SETTLE_STEPS};</li>
 *   <li>PhysX, Jolt and unknown backends: Camafy lets go of the joint for one physics step every
 *   {@link #PROBE_TICKS} ticks and reads the force that would part the two from how fast the
 *   anchors start to part ({@code effective mass x acceleration}), then joins them again at the
 *   original anchors; the first look is what it holds when it set;</li>
 *   <li>PhysX also hands the engine the break force plus the weight the joint may be holding
 *   ({@link #weightAllowance}) as its own break force once the joint has settled, so a sudden
 *   blow between two looks (a ship ramming the glued one) tears it at once. On Jolt that waits
 *   for the next look.</li>
 * </ul>
 */
final class ShipJointRegistry {
    static final ResourceLocation HOOK = Camafy.id("joints");

    /** m/N handed to VS: 1 mm per meganewton on the classic backend, rigid for any ship. */
    static final double COMPLIANCE = 1.0e-9;
    /** Physics steps after a joint is made before it may tear (it pulls a small mismatch together). */
    private static final int SETTLE_STEPS = 5;
    /** Classic: physics steps after settling whose average force is what the joint holds when it set. */
    private static final int BASELINE_STEPS = 10;
    /** The torque that breaks a joint's weight allowance is the allowance at this lever (m). */
    private static final double ALLOWANCE_ARM = 1.0;
    /** Consecutive physics steps a joint's load must stay over its break force before it tears. */
    private static final int OVERLOAD_STEPS = 2;
    /** Game ticks VS may take to make a joint before Camafy gives up on it. */
    private static final int PENDING_TICKS = 200;
    /** Ticks in a row VS's adapter must be missing an active joint before it counts as dropped. */
    private static final int MISSING_TICKS = 3;
    /** Probe mode: game ticks between two looks at the pull. */
    static final int PROBE_TICKS = 10;
    /** Probe mode: physics steps watched once the joint has been let go of. */
    private static final int PROBE_WINDOW = 4;
    /** Probe mode: a change of relative velocity in one step smaller than this (m/s) is noise. */
    private static final double PROBE_NOISE = 1.0e-4;
    /** Probe mode: ticks to wait for VS to join a probed joint again before it counts as dropped. */
    private static final int PROBE_TIMEOUT_TICKS = 40;

    /** How a joint's pull is known. */
    enum Mode {
        /** Classic: its force from stretch / compliance, every step. */
        COMPLIANCE("compliance"),
        /** PhysX: probed, and the engine's own break force against sudden blows. */
        NATIVE("probe+native"),
        /** Jolt and unknown backends: probed. */
        PROBE("probe");

        final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    /** Every live joint (server thread). */
    private static final List<Handle> LIVE = new ArrayList<>();
    /** The physics thread's view: joints by the ship whose hook measures them (copy on write). */
    private static volatile Map<Long, Handle[]> byShip = Map.of();
    private static boolean hookRegistered;

    private ShipJointRegistry() {}

    /** {@code -Dcamafy.jointLoadMode=compliance|native|probe} overrides the backend's (tests). */
    static Mode mode(MinecraftServer server) {
        String forced = System.getProperty("camafy.jointLoadMode");
        if (forced != null) {
            try {
                return Mode.valueOf(forced.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // fall through to the backend's
            }
        }
        String backend = PhysicsBackendProbe.name(server);
        if ("KRUNCH_CLASSIC".equals(backend)) return Mode.COMPLIANCE;
        if ("KRUNCH_PHYSX".equals(backend)) return Mode.NATIVE;
        return Mode.PROBE;
    }

    // ---- server thread ---------------------------------------------------------------------

    @Nullable
    static Handle glue(ServerLevel level, long shipId, long otherId, Vec3 worldPoint, ShipJoints.Settings settings,
                       Vec3[] anchorsOut) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        if (ship == null) return null;
        LoadedServerShip other = null;
        if (otherId != ShipJoints.GROUND) {
            other = VsTyped.loadedServer(level, otherId);
            if (other == null) return null;
        }

        Vector3d anchor = VsTyped.toShip(ship.getTransform(), VsTyped.jvec(worldPoint));
        Quaterniond rotation = new Quaterniond(ship.getTransform().getShipToWorldRotation()).invert();
        Vector3d otherAnchor;
        Quaterniond otherRotation;
        if (other != null) {
            otherAnchor = VsTyped.toShip(other.getTransform(), VsTyped.jvec(worldPoint));
            otherRotation = new Quaterniond(other.getTransform().getShipToWorldRotation()).invert();
        } else {
            otherAnchor = VsTyped.jvec(worldPoint);
            otherRotation = new Quaterniond();
        }
        if (!finite(anchor) || !finite(otherAnchor)) return null;

        Handle handle = new Handle(level, VsTyped.dimensionId(level), shipId, otherId, anchor, rotation, otherAnchor,
                otherRotation, settings, mode(level.getServer()), level.getServer().getTickCount(),
                weightAllowance(level, ship, other));
        GameToPhysicsAdapter adapter = ValkyrienSkiesMod.getOrCreateGTPA(handle.dimension);
        adapter.addJoint(handle.vsJoint(false), 0, handle::created);

        LIVE.add(handle);
        ensureHook();
        publish();
        anchorsOut[0] = VsTyped.vec(anchor);
        anchorsOut[1] = VsTyped.vec(otherAnchor);
        return handle;
    }

    /**
     * The most weight a joint may be holding at rest (N): the ship's weight on the ground, the
     * lighter ship's between two (a static ship weighs nothing here). What the engine's own break
     * force allows on top of the break force.
     */
    private static double weightAllowance(ServerLevel level, LoadedServerShip ship, @Nullable LoadedServerShip other) {
        double a = weight(level, ship);
        if (other == null) return a;
        double b = weight(level, other);
        if (ship.isStatic()) return b;
        if (other.isStatic()) return a;
        return Math.min(a, b);
    }

    private static double weight(ServerLevel level, LoadedServerShip ship) {
        if (ship.isStatic()) return 0.0;
        double mass = VsTyped.mass(ship);
        double g = ShipGravities.actingOn(level, ship).length();
        double w = mass * g;
        return w > 0.0 && Double.isFinite(w) ? w : 0.0;
    }

    static void remove(VsBackend.JointHandle jointHandle) {
        if (!(jointHandle instanceof Handle handle) || !handle.state.live()) return;
        if (handle.state == ShipJoint.State.ACTIVE && !handle.probing) {
            end(handle, ShipJoint.State.REMOVED, "removed by its owner", true);
        } else {
            // pending (or being joined again after a probe): VS may still make it; the tick takes
            // it out again as soon as it has an id
            handle.cancelled = true;
        }
    }

    static List<ShipJoint> jointsOf(ServerLevel level, long ship) {
        List<ShipJoint> out = new ArrayList<>(2);
        String dimension = VsTyped.dimensionId(level);
        for (Handle h : LIVE) {
            if (h.state.live() && !h.cancelled && h.dimension.equals(dimension) && (h.ship == ship || h.other == ship)
                    && h.joint != null) {
                out.add(h.joint);
            }
        }
        return out;
    }

    static void tick(MinecraftServer server) {
        if (LIVE.isEmpty()) return;
        long now = server.getTickCount();
        boolean changed = false;
        for (Iterator<Handle> it = LIVE.iterator(); it.hasNext(); ) {
            Handle h = it.next();
            if (h.state == ShipJoint.State.PENDING) pending(h, now);
            if (h.state == ShipJoint.State.ACTIVE) active(h, now);
            if (!h.state.live()) {
                it.remove();
                changed = true;
            }
        }
        if (changed) publish();
    }

    private static void pending(Handle h, long now) {
        int id = h.createdId;
        if (id == Handle.NOT_YET) {
            if (now - h.madeTick > PENDING_TICKS) {
                h.endReason = "VS didn't make it within " + PENDING_TICKS + " ticks";
                h.state = ShipJoint.State.FAILED;
            }
            return;
        }
        if (id < 0) {
            h.endReason = "VS refused it (a ship wasn't in the physics world)";
            h.state = ShipJoint.State.FAILED;
            return;
        }
        h.vsId = id;
        if (h.cancelled) {
            end(h, ShipJoint.State.REMOVED, "removed by its owner before VS made it", true);
            return;
        }
        h.state = ShipJoint.State.ACTIVE;
        h.nextProbe = now + PROBE_TICKS;
    }

    private static void active(Handle h, long now) {
        // a ship VS took out of physics took the joint with it
        if (VsTyped.loadedServer(h.level, h.ship) == null
                || (h.other != ShipJoints.GROUND && VsTyped.loadedServer(h.level, h.other) == null)) {
            h.probing = false;
            end(h, ShipJoint.State.DROPPED, "a ship left the physics world", false);
            return;
        }
        if (h.probing) {
            probing(h, now);
            return;
        }
        GameToPhysicsAdapter adapter = ValkyrienSkiesMod.getOrCreateGTPA(h.dimension);
        // the adapter refreshes its map every physics step (clear, then refill): one miss is noise
        if (adapter.getJointById(h.vsId) == null) {
            if (++h.missing >= MISSING_TICKS) {
                end(h, ShipJoint.State.DROPPED, "VS no longer has it", false);
                return;
            }
        } else {
            h.missing = 0;
        }
        String tear = h.tearReason;
        if (tear != null) {
            end(h, ShipJoint.State.TORN, tear, true);
            return;
        }
        if (h.mode == Mode.NATIVE && !h.limitSet && h.settled) {
            // settled: from now on the physics engine breaks it at its break force
            h.limitSet = true;
            if (Double.isFinite(h.settings.breakForce()) || Double.isFinite(h.settings.breakTorque())) {
                adapter.updateJoint(new VSJointAndId(h.vsId, h.vsJoint(true)));
            }
        }
        if (h.mode != Mode.COMPLIANCE && h.settled && Double.isFinite(h.settings.breakForce()) && now >= h.nextProbe) {
            // let go for one physics step, then join again at the same anchors
            h.probing = true;
            h.probeStart = now;
            h.reprobedId = Handle.NOT_YET;
            adapter.removeJoint(h.vsId);
            adapter.addJoint(h.vsJoint(true), 1, h::reprobed);
        }
    }

    /** Probe mode: waits for VS to join the joint again, then judges what the free step showed. */
    private static void probing(Handle h, long now) {
        int id = h.reprobedId;
        if (id == Handle.NOT_YET) {
            if (now - h.probeStart > PROBE_TIMEOUT_TICKS) {
                h.probing = false;
                h.endReason = "VS didn't join it again after a probe";
                h.state = ShipJoint.State.DROPPED;
            }
            return;
        }
        if (id < 0) {
            h.probing = false;
            h.endReason = "VS refused to join it again after a probe (a ship left the physics world)";
            h.state = ShipJoint.State.DROPPED;
            return;
        }
        h.vsId = id;
        if (h.cancelled) {
            h.probing = false;
            end(h, ShipJoint.State.REMOVED, "removed by its owner", true);
            return;
        }
        if (!h.probeDone) {
            // the physics thread is still watching (or can't: a ship went static): give up in time
            if (now - h.probeStart > PROBE_TIMEOUT_TICKS) {
                h.probing = false;
                h.nextProbe = now + PROBE_TICKS;
            }
            return;
        }
        h.probing = false;
        h.probeDone = false;
        h.nextProbe = now + PROBE_TICKS;
        String tear = h.tearReason;
        if (tear != null) end(h, ShipJoint.State.TORN, tear, true);
    }

    private static void end(Handle h, ShipJoint.State state, String reason, boolean removeFromVs) {
        if (removeFromVs && h.vsId >= 0) {
            ValkyrienSkiesMod.getOrCreateGTPA(h.dimension).removeJoint(h.vsId);
        }
        h.endReason = reason;
        h.state = state;
    }

    static void clear() {
        for (Handle h : LIVE) {
            h.endReason = "the server stopped";
            h.state = h.state == ShipJoint.State.PENDING ? ShipJoint.State.FAILED : ShipJoint.State.DROPPED;
        }
        LIVE.clear();
        publish();
    }

    /** Rebuilds the physics thread's view from {@link #LIVE}. */
    private static void publish() {
        Map<Long, List<Handle>> grouped = new HashMap<>();
        for (Handle h : LIVE) {
            if (h.state.live()) grouped.computeIfAbsent(h.ship, id -> new ArrayList<>(1)).add(h);
        }
        Map<Long, Handle[]> next = new HashMap<>(grouped.size() * 2);
        grouped.forEach((id, list) -> next.put(id, list.toArray(new Handle[0])));
        byShip = next;
    }

    private static void ensureHook() {
        if (hookRegistered) return;
        hookRegistered = true;
        ForceHooks.register(HOOK, (TypedPhysicsHook) ShipJointRegistry::measure);
    }

    // ---- physics thread --------------------------------------------------------------------

    /** Once per physics step per ship: measures the joints this ship anchors. */
    private static void measure(PhysShip ship, PhysLevel level, double dt) {
        Map<Long, Handle[]> map = byShip;
        if (map.isEmpty()) return;
        Handle[] handles = map.get(ship.getId());
        if (handles == null) return;
        for (Handle h : handles) {
            if (h.createdId < 0) continue; // not in VS yet (or refused)
            PhysShip other = null;
            if (h.other != ShipJoints.GROUND) {
                other = level.getShipById(h.other);
                if (other == null) continue;
            }
            h.measure(ship, other, dt);
        }
    }

    private static boolean finite(Vector3dc v) {
        return Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z());
    }

    /** {@code (r x n) . I^-1 (r x n)} for a ship, world axes; 0 for a static ship. */
    private static double angularTerm(PhysShip ship, Vector3dc r, Vector3dc n) {
        if (ship.isStatic()) return 0.0;
        Vector3d w = r.cross(n, new Vector3d());
        ship.getTransform().getShipToWorldRotation().transformInverse(w);
        Matrix3d inverse = new Matrix3d(ship.getMomentOfInertia());
        if (Math.abs(inverse.determinant()) < 1.0e-12) return 0.0;
        inverse.invert();
        Vector3d x = inverse.transform(w, new Vector3d());
        double term = w.dot(x);
        return term > 0.0 && Double.isFinite(term) ? term : 0.0;
    }

    private static double inverseMass(PhysShip ship) {
        if (ship.isStatic()) return 0.0;
        double m = ship.getMass();
        return m > 0.0 && Double.isFinite(m) ? 1.0 / m : 0.0;
    }

    /** One joint's live side. */
    static final class Handle implements VsBackend.JointHandle {
        static final int NOT_YET = Integer.MIN_VALUE;

        final ServerLevel level;
        final String dimension;
        final long ship;
        final long other;
        final Vector3dc anchor;
        final Quaterniondc rotation;
        final Vector3dc otherAnchor;
        final Quaterniondc otherRotation;
        final ShipJoints.Settings settings;
        final Mode mode;
        final long madeTick;
        /** N: the weight this joint may be holding at rest (PhysX's own break force allows it on top). */
        final double allowance;

        @Nullable
        ShipJoint joint;
        volatile ShipJoint.State state = ShipJoint.State.PENDING;
        /** What VS's callback gave (physics thread): NOT_YET, -1 refused, else the id. */
        volatile int createdId = NOT_YET;
        volatile int vsId = -1;
        volatile boolean cancelled;
        volatile String endReason = "";
        /** Set on the physics thread once the joint must tear; the server thread ends it. */
        @Nullable
        volatile String tearReason;
        int missing;

        // probe mode (server thread, except where noted)
        volatile boolean probing;
        long probeStart;
        long nextProbe;
        /** VS's callback for the joint joined again (physics thread). */
        volatile int reprobedId = NOT_YET;
        /** Set by the physics thread when a probe's window is over. */
        volatile boolean probeDone;
        /** Set by the physics thread once the joint has been measured past its settling steps. */
        volatile boolean settled;
        /** Native mode: whether VS has been handed the break force (server thread). */
        boolean limitSet;

        // measurements (physics thread writes, anyone reads)
        volatile double stretch = Double.NaN;
        volatile double twist = Double.NaN;
        volatile double separating = Double.NaN;
        volatile double load = Double.NaN;
        volatile double peakLoad = Double.NaN;

        // physics thread only
        private int steps;
        private int overSteps;
        /** -1: not watching; else steps watched in the current probe. */
        private int probeSteps = -1;
        private double probePeak;
        private boolean probeFound;
        private boolean probeHasBaseline;
        private final Vector3d probeDirection = new Vector3d();
        private final Vector3d probeBaseline = new Vector3d();
        /** The joint's force (classic: every step; else: at the latest look), and what it held when it set. */
        private final Vector3d force = new Vector3d();
        private final Vector3d torque = new Vector3d();
        private final Vector3d forceBaseline = new Vector3d();
        private final Vector3d torqueBaseline = new Vector3d();

        private final Vector3d a = new Vector3d();
        private final Vector3d b = new Vector3d();
        private final Vector3d ra = new Vector3d();
        private final Vector3d rb = new Vector3d();
        private final Vector3d va = new Vector3d();
        private final Vector3d vb = new Vector3d();
        private final Vector3d n = new Vector3d();
        private final Vector3d dv = new Vector3d();
        private final Quaterniond qa = new Quaterniond();
        private final Quaterniond qb = new Quaterniond();

        Handle(ServerLevel level, String dimension, long ship, long other, Vector3dc anchor, Quaterniondc rotation,
               Vector3dc otherAnchor, Quaterniondc otherRotation, ShipJoints.Settings settings, Mode mode,
               long madeTick, double allowance) {
            this.level = level;
            this.dimension = dimension;
            this.ship = ship;
            this.other = other;
            this.anchor = new Vector3d(anchor);
            this.rotation = new Quaterniond(rotation);
            this.otherAnchor = new Vector3d(otherAnchor);
            this.otherRotation = new Quaterniond(otherRotation);
            this.settings = settings;
            this.mode = mode;
            this.madeTick = madeTick;
            this.allowance = allowance;
        }

        /**
         * The joint as VS gets it (a fresh object each time: VS keeps what it is given). A new joint
         * is made without the physics engine's break force ({@code withLimit} false): it first pulls
         * whatever mismatch or relative motion the two bodies still had together, which could
         * break it on the spot, and gets its break force once it has settled.
         */
        VSFixedJoint vsJoint(boolean withLimit) {
            VSJointMaxForceTorque limit = null;
            if (withLimit && (Double.isFinite(settings.breakForce()) || Double.isFinite(settings.breakTorque()))) {
                limit = new VSJointMaxForceTorque(limit(settings.breakForce() + allowance),
                        limit(settings.breakTorque() + allowance * ALLOWANCE_ARM));
            }
            return new VSFixedJoint(ship, new VSJointPose(new Vector3d(anchor), new Quaterniond(rotation)),
                    other == ShipJoints.GROUND ? null : Long.valueOf(other),
                    new VSJointPose(new Vector3d(otherAnchor), new Quaterniond(otherRotation)), limit, COMPLIANCE);
        }

        private static float limit(double value) {
            return Double.isFinite(value) ? (float) Math.min(value, Float.MAX_VALUE) : Float.MAX_VALUE;
        }

        /** VS's callback, physics thread. */
        void created(Integer id) {
            createdId = id == null ? -1 : id;
        }

        /** VS's callback after a probe, physics thread. */
        void reprobed(Integer id) {
            reprobedId = id == null ? -1 : id;
        }

        void measure(PhysShip ship, @Nullable PhysShip other, double dt) {
            ShipTransform t = ship.getTransform();
            t.getShipToWorld().transformPosition(anchor, a);
            ra.set(a).sub(t.getPositionInWorld());
            ship.getAngularVelocity().cross(ra, va).add(ship.getVelocity());
            t.getShipToWorldRotation().mul(rotation, qa);
            if (other != null) {
                ShipTransform o = other.getTransform();
                o.getShipToWorld().transformPosition(otherAnchor, b);
                rb.set(b).sub(o.getPositionInWorld());
                other.getAngularVelocity().cross(rb, vb).add(other.getVelocity());
                o.getShipToWorldRotation().mul(otherRotation, qb);
            } else {
                b.set(otherAnchor);
                vb.zero();
                qb.set(otherRotation);
            }
            double d = a.distance(b);
            va.sub(vb); // the anchors' relative velocity from here on
            double sep = 0.0;
            if (d > 1.0e-9) {
                n.set(a).sub(b).div(d);
                sep = va.dot(n);
            }
            qa.conjugate().mul(qb);
            if (qa.w < 0.0) qa.set(-qa.x, -qa.y, -qa.z, -qa.w); // the shorter way round
            double angle = 2.0 * Math.acos(Math.min(1.0, qa.w));
            stretch = d;
            twist = angle;
            separating = sep;
            // a joint settles only while both bodies move (a static ship let go of later jolts it)
            if (ship.isStatic() || (other != null && other.isStatic())) return;
            steps++;
            if (steps > SETTLE_STEPS) settled = true;

            if (mode == Mode.COMPLIANCE) {
                compliance(angle);
            } else {
                probe(ship, other, dt);
            }
            if (steps > SETTLE_STEPS && tearReason == null) {
                String engine = mode == Mode.NATIVE ? " - the physics engine broke it" : "";
                if (d > settings.tearDistance()) {
                    tearReason = String.format(Locale.ROOT, "dragged apart: anchors %.3f m apart (tears at %.3f m)%s",
                            d, settings.tearDistance(), engine);
                } else if (angle > settings.tearAngle()) {
                    tearReason = String.format(Locale.ROOT, "wrenched apart: turned %.3f rad (tears at %.3f rad)%s",
                            angle, settings.tearAngle(), engine);
                }
            }
        }

        /**
         * Classic: the joint's force is its stretch over its compliance (as a vector, from b's
         * anchor to a's), its torque the turn between the bodies over it, every step. What it holds
         * when it has set (a share of a resting ship's weight, a hanging one's whole weight) is its
         * average over the {@link #BASELINE_STEPS} steps after {@link #SETTLE_STEPS}; the pull is
         * the change from that.
         */
        private void compliance(double angle) {
            force.set(a).sub(b).div(COMPLIANCE);
            double half = Math.sqrt(Math.max(0.0, 1.0 - qa.w * qa.w)); // sin(angle / 2)
            if (half > 1.0e-12) {
                torque.set(qa.x, qa.y, qa.z).mul(angle / half / COMPLIANCE);
            } else {
                torque.set(qa.x, qa.y, qa.z).mul(2.0 / COMPLIANCE);
            }
            if (steps <= SETTLE_STEPS) return;
            if (steps <= SETTLE_STEPS + BASELINE_STEPS) {
                forceBaseline.fma(1.0 / BASELINE_STEPS, force);
                torqueBaseline.fma(1.0 / BASELINE_STEPS, torque);
                return;
            }
            double pull = force.sub(forceBaseline).length();
            double twisting = torque.sub(torqueBaseline).length();
            report(pull);
            if (pull > settings.breakForce() || twisting > settings.breakTorque()) {
                if (++overSteps >= OVERLOAD_STEPS && tearReason == null) {
                    tearReason = pull > settings.breakForce()
                            ? String.format(Locale.ROOT, "pulled apart: %.0f N more on it than the %.0f N it held when it "
                            + "set, breaks at %.0f N", pull, forceBaseline.length(), settings.breakForce())
                            : String.format(Locale.ROOT, "twisted apart: %.0f N m more on it than when it set, breaks at "
                            + "%.0f N m", twisting, settings.breakTorque());
                }
            } else {
                overSteps = 0;
            }
        }

        /**
         * PhysX and Jolt: while the server lets go of the joint and joins it again, each physics
         * step the joint is away changes the anchors' relative velocity by the free
         * {@code acceleration x dt}, all the same way; joining again takes back all of it at once.
         * So the first change worth the name after the let-go is one free step's (how many steps
         * the joint is away differs between backends: PhysX applies a joint change a step later
         * than Jolt). The force that would part the two is that change over dt, divided by the
         * pair's inverse effective mass along it (as a vector). The first look is what the joint
         * holds when it has set; the pull is the change from that.
         */
        private void probe(PhysShip ship, @Nullable PhysShip other, double dt) {
            if (!probing || probeDone) {
                probeSteps = -1;
                return;
            }
            if (probeSteps < 0) {
                probeSteps = 0;
                probeFound = false;
                probePeak = 0.0;
                probeBaseline.set(va);
                return;
            }
            probeSteps++;
            dv.set(va).sub(probeBaseline);
            probeBaseline.set(va);
            double change = dv.length();
            if (!probeFound && change > PROBE_NOISE) {
                probeFound = true;
                probePeak = change;
                probeDirection.set(dv);
            }
            if (probeSteps < PROBE_WINDOW || reprobedId == NOT_YET) return;
            force.zero();
            if (probeFound && dt > 0.0) {
                probeDirection.normalize();
                double inverse = inverseMass(ship) + angularTerm(ship, ra, probeDirection);
                if (other != null) inverse += inverseMass(other) + angularTerm(other, rb, probeDirection);
                double magnitude = inverse > 0.0 ? probePeak / dt / inverse : 1.0e12;
                force.set(probeDirection).mul(magnitude);
            }
            if (!probeHasBaseline) {
                probeHasBaseline = true;
                forceBaseline.set(force);
            }
            double pull = force.sub(forceBaseline).length();
            report(pull);
            if (pull > settings.breakForce() && tearReason == null) {
                tearReason = String.format(Locale.ROOT, "pulled apart: %.0f N more on it than the %.0f N it held when it "
                        + "set (let go for a step to measure), breaks at %.0f N", pull, forceBaseline.length(),
                        settings.breakForce());
            }
            probeSteps = -1;
            probeDone = true;
        }

        private void report(double force) {
            load = force;
            double peak = peakLoad;
            if (!(force <= peak)) peakLoad = force;
        }

        @Override
        public void bind(ShipJoint joint) {
            this.joint = joint;
        }

        @Override
        public ShipJoint.State state() {
            return state;
        }

        @Override
        public int vsId() {
            return vsId;
        }

        @Override
        public double stretch() {
            return stretch;
        }

        @Override
        public double twist() {
            return twist;
        }

        @Override
        public double separatingSpeed() {
            return separating;
        }

        @Override
        public double load() {
            return load;
        }

        @Override
        public double peakLoad() {
            return peakLoad;
        }

        @Override
        public String endReason() {
            return endReason;
        }

        @Override
        public String loadMode() {
            return mode.label;
        }
    }
}
