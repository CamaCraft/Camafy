package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.PhysShip;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Every loaded ship's motion at the start of its last two physics steps, for
 * {@link CollisionBridge}. VS reports a contact after its solver has acted on it, so the
 * velocities in the report are what the two bodies do afterwards: a hard crash reads as two
 * bodies already parting. These are what met.
 *
 * <p><b>Threads.</b> Each ship's force queue writes its record on the physics thread at the
 * start of the ship's step ({@link #record}); the collision listener reads it on the same thread
 * straight after the step ({@link #pointVelocities}). A ship lives in one dimension, whose physics
 * runs on one thread, so a record is only ever touched by that thread (the map itself is
 * concurrent). Nothing is recorded while nobody listens to ship collisions ({@link #wanted}), and
 * the server thread drops the records of ships that stopped stepping ({@link #prune}).
 */
final class StepMotion {
    /** Values per step: centre of mass (world), velocity, spin, and System.nanoTime() when recorded. */
    private static final int STEP = 10;
    /** A record older than this (ns) says nothing about the step that just ran. */
    private static final double FRESH_NANOS = 0.5e9;
    /** Records not renewed for this long (ns) are dropped: their ship unloaded. */
    private static final double FORGET_NANOS = 10.0e9;

    /** Ship id: its latest step, then the one before, {@link #STEP} values each. */
    private static final ConcurrentHashMap<Long, double[]> MOTION = new ConcurrentHashMap<>();
    /** Whether anyone listens to ship collisions (set with the bridge's filter). */
    static volatile boolean wanted;
    /** Set when reading a ship failed: nothing more is recorded this session. */
    private static volatile boolean failed;

    private StepMotion() {}

    /** Physics thread, at the start of a ship's step. Never throws: after a failure it records nothing more. */
    static void record(PhysShip ship) {
        if (!wanted || failed) return;
        try {
            Vector3dc c = ship.getTransform().getPositionInWorld();
            Vector3dc v = ship.getVelocity();
            Vector3dc w = ship.getAngularVelocity();
            double[] m = MOTION.computeIfAbsent(ship.getId(), id -> {
                double[] fresh = new double[2 * STEP];
                fresh[STEP - 1] = Double.NaN;
                fresh[2 * STEP - 1] = Double.NaN;
                return fresh;
            });
            System.arraycopy(m, 0, m, STEP, STEP);
            m[0] = c.x();
            m[1] = c.y();
            m[2] = c.z();
            m[3] = v.x();
            m[4] = v.y();
            m[5] = v.z();
            m[6] = w.x();
            m[7] = w.y();
            m[8] = w.z();
            m[9] = System.nanoTime();
        } catch (Throwable t) {
            failed = true;
            Camafy.LOGGER.warn("Camafy: couldn't read a ship's motion on the physics thread; ship collisions carry only "
                    + "VS's own (after the solver) speeds from now on", t);
        }
    }

    /**
     * Physics thread: the velocity (m/s) of ship {@code id}'s material at a world point at the
     * start of its latest physics step ({@code out[at..at+2]}) and of the step before
     * ({@code out[at+3..at+5]}). NaN where there is no fresh record of that step (a body that is
     * no ship, a ship not stepped yet, or nobody listening).
     */
    static void pointVelocities(long id, double px, double py, double pz, double[] out, int at) {
        double[] m = wanted && !failed ? MOTION.get(id) : null;
        double now = System.nanoTime();
        for (int k = 0; k < 2; k++) {
            int o = k * STEP;
            int d = at + 3 * k;
            if (m == null || !(now - m[o + 9] <= FRESH_NANOS)) {
                out[d] = Double.NaN;
                out[d + 1] = Double.NaN;
                out[d + 2] = Double.NaN;
                continue;
            }
            double rx = px - m[o];
            double ry = py - m[o + 1];
            double rz = pz - m[o + 2];
            double wx = m[o + 6];
            double wy = m[o + 7];
            double wz = m[o + 8];
            out[d] = m[o + 3] + wy * rz - wz * ry;
            out[d + 1] = m[o + 4] + wz * rx - wx * rz;
            out[d + 2] = m[o + 5] + wx * ry - wy * rx;
        }
    }

    /** Server thread, now and then: forgets the ships that stopped stepping. */
    static void prune() {
        if (MOTION.isEmpty()) return;
        double now = System.nanoTime();
        MOTION.values().removeIf(m -> !(now - m[9] <= FORGET_NANOS));
    }

    /** A new server session: nothing from the old one. */
    static void clear() {
        MOTION.clear();
    }
}
