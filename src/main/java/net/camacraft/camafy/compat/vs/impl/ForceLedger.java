package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.PhysShip;

import java.util.Deque;
import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every force and torque Valkyrien Skies 2.4.11 applied to a ship in its last physics step, whoever applied it,
 * for the {@link ContactGovernor}: deliberate work is credited, never judged.
 *
 * <p>In VS 2.4.11 every force call on a physics ship, from any mod (VMod's physgun, Zero Point thrusters, Camafy's
 * own {@code ShipForces}, Full Stop through it) and from VS itself (its aerodynamic drag and lift), lands in the
 * ship's six force queues, which {@code PhysShipImpl.applyQueuedForces} drains into the rigid body once a step,
 * right before the step is integrated. A mixin ({@code mixin.vs.PhysShipForceLedgerMixin}) reads the queues there,
 * so this ledger holds what acted on the step: world-axis force and torque sums. What it can't see is what VS's
 * engine does natively: gravity, buoyancy, fluid drag, contacts and joints, which is exactly what the governor
 * judges.
 *
 * <p>Physics thread: {@link #record} runs in a ship's step, {@link #take} in its next one (the same thread).
 */
public final class ForceLedger {
    /** Ship id: the force (N) and torque (N m) sums, world axes, of its last physics step. */
    private static final ConcurrentHashMap<Long, double[]> LAST = new ConcurrentHashMap<>();
    /** Ship id: a correction the governor itself applied as a force this step, kept out of the credit. */
    private static final ConcurrentHashMap<Long, double[]> OWN = new ConcurrentHashMap<>();
    /** Ship id: the motion the governor wants this step to end at (vx vy vz wx wy wz, world axes) and the step's dt. */
    private static final ConcurrentHashMap<Long, double[]> TARGET = new ConcurrentHashMap<>();
    private static volatile boolean seen;
    private static volatile boolean broken;

    private ForceLedger() {}

    /** Whether the ledger runs (the mixin applied and nothing failed): without it nothing can be credited. */
    static boolean working() {
        return seen && !broken;
    }

    /**
     * Called by the mixin at the head of {@code applyQueuedForces}, with the ship's queues as they are then. Never
     * throws: after a failure it records nothing more, and the governor stands down.
     */
    public static void record(Object self, Deque<Vector3dc> invForces, Deque<Vector3dc> invTorques,
                              Deque<Vector3dc> rotForces, Deque<Vector3dc> rotTorques,
                              Deque<Vector3dc> invPosForces, Deque<Vector3dc> invPosPositions) {
        if (broken) return;
        try {
            PhysShip ship = (PhysShip) self;
            Quaterniondc rotation = ship.getTransform().getShipToWorldRotation();
            double[] s = new double[6];
            Vector3d scratch = new Vector3d();
            for (Vector3dc f : invForces) add(s, 0, f);
            for (Vector3dc t : invTorques) add(s, 3, t);
            for (Vector3dc f : rotForces) add(s, 0, rotation.transform(scratch.set(f)));
            for (Vector3dc t : rotTorques) add(s, 3, rotation.transform(scratch.set(t)));
            Iterator<Vector3dc> at = invPosPositions.iterator();
            for (Vector3dc f : invPosForces) {
                add(s, 0, f);
                if (!at.hasNext()) break;
                // the body offset VS hands the rigid body, in ship axes: its moment about the centre of mass
                Vector3d arm = rotation.transform(new Vector3d(at.next()));
                add(s, 3, arm.cross(f));
            }
            double[] target = TARGET.remove(ship.getId());
            if (target != null && correct(ship, rotation, s, target, invForces, invTorques)) {
                // the governor fixed this step's outcome: nothing in it is credited
                java.util.Arrays.fill(s, 0.0);
            }
            double[] own = OWN.remove(ship.getId());
            if (own != null) {
                for (int i = 0; i < 6; i++) s[i] -= own[i];
            }
            for (double d : s) {
                if (!Double.isFinite(d)) return; // a NaN force is VS's problem; this step simply isn't credited
            }
            if (LAST.size() > 4096) LAST.clear(); // ships that unloaded leave one record each: never let them pile up
            LAST.put(ship.getId(), s);
            seen = true;
        } catch (Throwable t) {
            broken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:force-ledger",
                    "Camafy can't read Valkyrien Skies' ship forces; its contact governor stands down: {}", t.toString());
        }
    }

    /**
     * Ends this step at the governor's target: whatever is queued (mods' forces, VS's own drag worked out from the
     * motion being taken back) is cancelled and the force that takes the motion the step starts with to the target
     * is queued instead, so only what VS's engine adds natively (gravity, buoyancy, contacts) remains.
     */
    private static boolean correct(PhysShip ship, Quaterniondc rotation, double[] queued, double[] target,
                                   Deque<Vector3dc> invForces, Deque<Vector3dc> invTorques) {
        double dt = target[6];
        double mass = ship.getMass();
        if (!(dt > 0.0) || !(mass > 0.0) || !Double.isFinite(mass)) return false;
        Vector3dc v = ship.getVelocity();
        Vector3dc w = ship.getAngularVelocity();
        Vector3d force = new Vector3d(target[0] - v.x(), target[1] - v.y(), target[2] - v.z()).mul(mass / dt)
                .sub(queued[0], queued[1], queued[2]);
        org.joml.Matrix3d r = rotation.get(new org.joml.Matrix3d());
        org.joml.Matrix3d inertia = new org.joml.Matrix3d(r).mul(new org.joml.Matrix3d(ship.getMomentOfInertia()))
                .mul(new org.joml.Matrix3d(r).transpose());
        Vector3d torque = inertia.transform(new Vector3d(target[3] - w.x(), target[4] - w.y(), target[5] - w.z())).div(dt)
                .sub(queued[3], queued[4], queued[5]);
        if (!force.isFinite() || !torque.isFinite()) return false;
        invForces.add(force);
        invTorques.add(torque);
        return true;
    }

    /** The motion (world axes) the governor wants the ship's coming step to end at; applied by {@link #record}. */
    static void target(long shipId, Vector3dc velocity, Vector3dc spin, double dt) {
        if (TARGET.size() > 4096) TARGET.clear();
        TARGET.put(shipId, new double[]{velocity.x(), velocity.y(), velocity.z(), spin.x(), spin.y(), spin.z(), dt});
    }

    /** The forces and torques of the ship's last step (fx fy fz tx ty tz), or null if none were recorded. */
    static double[] take(long shipId) {
        return LAST.remove(shipId);
    }

    /** A force and torque the governor applies itself this step, so it isn't credited as deliberate work. */
    static void own(long shipId, Vector3dc force, Vector3dc torque) {
        double[] add = {force.x(), force.y(), force.z(), torque.x(), torque.y(), torque.z()};
        if (OWN.size() > 4096) OWN.clear();
        OWN.merge(shipId, add, (a, b) -> {
            for (int i = 0; i < 6; i++) a[i] += b[i];
            return a;
        });
    }

    /** A ship that stopped stepping (unloaded): its records go. */
    static void forget(long shipId) {
        LAST.remove(shipId);
        OWN.remove(shipId);
        TARGET.remove(shipId);
    }

    private static void add(double[] s, int at, Vector3dc v) {
        s[at] += v.x();
        s[at + 1] += v.y();
        s[at + 2] += v.z();
    }
}
