package net.camacraft.camafy.compat.vs.impl;

import net.minecraft.server.level.ServerLevel;
import org.joml.Matrix3dc;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.PhysShip;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The last three seconds of every ship's physics steps, written down for the spin watch ({@code compat.vs.ShipSpinWatch}):
 * per step the game tick and the time, the step's length, the ship's angular velocity and velocity as the step starts, the
 * force and torque anyone applied to it in the step before (VS's force queues, {@link ForceLedger}: mods through Camafy or
 * straight to VS, VS's own aerodynamics), the share of that torque that went through Camafy ({@code ShipForces}, the
 * physics hooks), the body's mass and inertia and whether it was static. A ring of {@value #STEPS} rows per ship, filled on
 * the physics thread as the contact governor reads the ledger, read by the server thread when the watch logs a spin, so a
 * spin that appears with no torque applied is the engine's own doing and one that comes with a torque names its size and
 * whether Camafy carried it. {@code -Dcamafy.shipSpinTrace=false} turns it off. Since 0.1.79.
 */
public final class SpinTrace {
    static final boolean ON = !"false".equalsIgnoreCase(System.getProperty("camafy.shipSpinTrace"));
    /** Rows kept per ship: three seconds at 60 steps a second. */
    static final int STEPS = 180;
    /** Rows printed per dump (the newest). */
    private static final int LINES = Integer.getInteger("camafy.shipSpinTraceLines", 30);
    // row layout
    private static final int TICK = 0, TIME = 1, DT = 2, W = 3, V = 6, F = 9, T = 12, MASS = 15, INERTIA = 16, STATIC = 19, OWN = 20;
    static final int STRIDE = 23;

    private SpinTrace() {
    }

    /** Physics thread, at the start of a ship's step: {@code applied} is the ledger's force and torque of the step before. */
    static void record(CamafyForceQueue q, PhysShip ship, double dt, double[] applied) {
        if (!ON) return;
        try {
            double[] t = q.trace;
            if (t == null) {
                t = new double[STEPS * STRIDE];
                q.trace = t;
            }
            int i = (q.traceAt % STEPS) * STRIDE;
            t[i + TICK] = CamafyForceQueue.gameTick();
            t[i + TIME] = System.nanoTime() * 1.0e-9;
            t[i + DT] = dt;
            Vector3dc w = ship.getAngularVelocity(), v = ship.getVelocity();
            t[i + W] = w.x();
            t[i + W + 1] = w.y();
            t[i + W + 2] = w.z();
            t[i + V] = v.x();
            t[i + V + 1] = v.y();
            t[i + V + 2] = v.z();
            for (int k = 0; k < 6; k++) t[i + F + k] = applied == null ? 0.0 : applied[k];
            t[i + MASS] = ship.getMass();
            Matrix3dc inertia = ship.getMomentOfInertia();
            t[i + INERTIA] = inertia.m00();
            t[i + INERTIA + 1] = inertia.m11();
            t[i + INERTIA + 2] = inertia.m22();
            t[i + STATIC] = ship.isStatic() ? 1.0 : 0.0;
            t[i + OWN] = q.ownTorque.x;
            t[i + OWN + 1] = q.ownTorque.y;
            t[i + OWN + 2] = q.ownTorque.z;
            q.ownTorque.zero();
            q.traceAt++;
        } catch (Throwable ignored) {
            // a log aid: never into VS's loop
        }
    }

    /** Server thread: the newest rows of the ship's trace as log lines (oldest first), or none without a trace. */
    public static List<String> dump(ServerLevel level, long shipId) {
        List<String> out = new ArrayList<>();
        if (!ON) return out;
        try {
            LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
            CamafyForceQueue q = ship == null ? null : ForceAttachments.existing(ship);
            double[] t = q == null ? null : q.trace;
            if (t == null) return out;
            double[] snap = t.clone();
            int at = q.traceAt;
            int n = Math.min(Math.min(LINES, STEPS), at);
            StringBuilder hooks = new StringBuilder();
            for (ForceHooks.Entry e : ForceHooks.snapshot()) hooks.append(hooks.length() == 0 ? "" : ", ").append(e.key());
            out.add(String.format(Locale.ROOT, "[Camafy] ship %d: its last %d physics steps, oldest first (F and T: the force and torque applied in the "
                            + "step before, by anyone; own: the torque Camafy carried; the ledger %s working; hooks: %s; continuous forces: %s)",
                    shipId, n, ForceLedger.working() ? "is" : "is NOT", hooks, q.continuousKeys()));
            double lastSpin = Double.NaN, lastTime = Double.NaN;
            for (int r = at - n; r < at; r++) {
                int i = (r % STEPS) * STRIDE;
                double spin = len(snap, i + W), speed = len(snap, i + V), force = len(snap, i + F), torque = len(snap, i + T), own = len(snap, i + OWN);
                double iMin = Math.min(snap[i + INERTIA], Math.min(snap[i + INERTIA + 1], snap[i + INERTIA + 2]));
                double gap = Double.isNaN(lastTime) ? 0.0 : (snap[i + TIME] - lastTime) * 1000.0;
                out.add(String.format(Locale.ROOT, "[Camafy]   %4d tick %d +%.0fms dt %.4f |w| %.3f (%.3f %.3f %.3f) d|w| %+.3f |v| %.3f F %.4f T %.6f own %.6f "
                                + "(T could turn it by %.3f) m %.4f I %.3e %.3e %.3e static %s",
                        r - at, (long) snap[i + TICK], gap, snap[i + DT], spin, snap[i + W], snap[i + W + 1], snap[i + W + 2],
                        Double.isNaN(lastSpin) ? 0.0 : spin - lastSpin, speed, force, torque, own,
                        iMin > 0.0 ? torque * snap[i + DT] / iMin : 0.0, snap[i + MASS],
                        snap[i + INERTIA], snap[i + INERTIA + 1], snap[i + INERTIA + 2], snap[i + STATIC] != 0.0));
                lastSpin = spin;
                lastTime = snap[i + TIME];
            }
        } catch (Throwable t) {
            out.add("[Camafy] the ship's trace can't be read: " + t);
        }
        return out;
    }

    private static double len(double[] a, int i) {
        return Math.sqrt(a[i] * a[i] + a[i + 1] * a[i + 1] + a[i + 2] * a[i + 2]);
    }
}
