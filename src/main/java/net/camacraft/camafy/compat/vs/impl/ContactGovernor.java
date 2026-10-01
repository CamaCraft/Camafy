package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.util.log.LogOnce;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.PhysShip;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The safety net under every ship's contacts: a physics step in which a ship touched something may not leave it
 * with more energy than it had, beyond a margin. Contacts can only reflect what met (a bounce gives back at most
 * the approach); a contact solver that hands out more than that is what flings a ship millions of blocks.
 *
 * <p><b>What is judged.</b> Only steps in which the ship was in contact: Valkyrien Skies reported a collision of
 * it that step (its collision events, which the PhysX and Jolt backends fire; heard by {@link CollisionBridge}),
 * or, since VS's default Krunch classic backend fires none, its world box was within half a metre of another
 * ship's or of the terrain's surface at one of the last two server ticks ({@link ContactProximity}). A ship in
 * free flight is never judged, whatever its speed, acceleration or spin: ships driven by thrusters (Zero Point)
 * legitimately go very fast and accelerate hard. Nor is the step after a teleport.
 *
 * <p><b>Deliberate work is credited, not judged.</b> Everything mods apply through Camafy in the step
 * (continuous forces, impulses, physics hooks: a test rig launching a ship, a piston, a motor, FullStop's
 * collision responses, which FullStop caps itself) is summed into one impulse and one angular impulse, and the
 * step is judged against the motion those alone would have left. What is judged is energy from anywhere else:
 * VS's contact solver, its joints, other mods' forces applied to VS directly.
 *
 * <p><b>The rule</b> ({@code valkyrienSkies.contactGovernorMarginMps}, M, default 10 m/s; r is the hull's
 * radius, its farthest point from the centre of mass): after a contact step the ship's speed may be at most the
 * credited speed plus M, and its kinetic energy at most the credited energy plus what gaining M in speed and
 * M / r in spin (its rim M faster) would be worth. So a contact may turn
 * motion into spin and back, a thruster or a bearing may keep driving while the hull scrapes along, but nothing
 * adds energy beyond that. When another ship could have reached it, that ship's energy joins the budget (a rotor
 * striking a raft hands the raft its own energy) and only the energy rule applies. Anything over is taken back
 * at the start of the next step (speed capped, then speed and spin scaled down together) and logged once a
 * second per ship. {@code valkyrienSkies.contactGovernor} turns it off.
 *
 * <p>It is a backstop, not the fix for the quarter-scale launch: that was Valkyrien Skies' air drag on scaled
 * ships, which adds its energy in free flight too ({@link ScaledShipPhysics} replaces it).
 *
 * <p>Physics thread only, except {@link #mark} (VS's collision listener, the same thread right after a step).
 */
final class ContactGovernor {
    /** Changes smaller than this (m/s) aren't worth a correction. */
    private static final double SPEED_SLACK = 1.0e-3;
    /** The smallest hull radius the spin margin assumes (m), so a small or unmeasured hull isn't held too tight. */
    private static final double MIN_RADIUS = 0.5;
    /** A ship that moved this much (m) further than its velocity carried it was teleported: that step isn't judged. */
    private static final double TELEPORT_SLACK = 2.0;
    /** Ships VS reported a collision for since their last step. */
    private static final Set<Long> TOUCHED = ConcurrentHashMap.newKeySet();

    private ContactGovernor() {}

    /** VS's collision listener: these bodies touched something in the step that just ran. */
    static void mark(long idA, long idB) {
        TOUCHED.add(idA);
        TOUCHED.add(idB);
    }

    static void clear() {
        TOUCHED.clear();
    }

    // ---- credit: what mods apply through Camafy (physics thread, the ship's own step) ------------------------

    /** A world force applied for this step, at a ship-space point (null: the centre of mass). */
    static void credit(@Nullable CamafyForceQueue q, PhysShip ship, Vector3dc force, @Nullable Vector3dc shipPos, double dt) {
        if (q == null || !(dt > 0.0)) return;
        try {
            double jx = force.x() * dt, jy = force.y() * dt, jz = force.z() * dt;
            if (!Double.isFinite(jx) || !Double.isFinite(jy) || !Double.isFinite(jz)) return;
            q.pushLinear.add(jx, jy, jz);
            if (shipPos != null) {
                Vector3d moment = ScaledShipPhysics.worldArm(ship, shipPos).cross(jx, jy, jz);
                if (finite(moment)) q.pushAngular.add(moment);
            }
        } catch (Throwable ignored) {
            // a credit that can't be worked out only leaves a smaller allowance
        }
    }

    /** A world force applied for this step at a world point. */
    static void creditAtWorld(@Nullable CamafyForceQueue q, PhysShip ship, Vector3dc force, Vector3dc worldPoint, double dt) {
        if (q == null || !(dt > 0.0)) return;
        try {
            Vector3d shipPos = ship.getTransform().getWorldToShip().transformPosition(new Vector3d(worldPoint));
            credit(q, ship, force, shipPos, dt);
        } catch (Throwable ignored) {
            // as above
        }
    }

    /** A world torque applied for this step. */
    static void creditTorque(@Nullable CamafyForceQueue q, Vector3dc torque, double dt) {
        if (q == null || !(dt > 0.0)) return;
        double x = torque.x() * dt, y = torque.y() * dt, z = torque.z() * dt;
        if (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)) q.pushAngular.add(x, y, z);
    }

    // ---- judging -------------------------------------------------------------------------------------------

    /**
     * Start of the ship's step: judges the step that just ended, takes back what a contact added, and remembers
     * the motion this step starts with. Clears what was credited to the step that ended.
     */
    static void step(CamafyForceQueue q, PhysShip ship, double dt) {
        boolean reported = TOUCHED.remove(ship.getId());
        boolean inReach = q.inReachUntilTick >= CamafyForceQueue.gameTick();
        try {
            if (!CamafyConfig.contactGovernor() || ship.isStatic() || !(dt > 0.0)) {
                q.governorPrimed = false;
                q.lastEnergy = 0.0;
                return;
            }
            Vector3dc pos = ship.getTransform().getPositionInWorld();
            Vector3d rawV = new Vector3d(ship.getVelocity());
            Vector3d nextV = new Vector3d(rawV);
            Vector3d nextW = new Vector3d(ship.getAngularVelocity());
            if ((reported || inReach) && q.governorPrimed && !teleported(q, pos, rawV, dt)) {
                judge(q, ship, dt, reported, inReach, nextV, nextW);
            }
            q.prevV.set(nextV);
            q.prevW.set(nextW);
            q.prevRawV.set(rawV);
            q.prevPos.set(pos);
            q.governorPrimed = finite(nextV) && finite(nextW) && finite(pos);
            double m = ship.getMass();
            q.lastEnergy = q.governorPrimed && m > 0.0 && Double.isFinite(m)
                    ? 0.5 * m * nextV.lengthSquared() + spinEnergy(worldInertia(ship), nextW) : 0.0;
        } finally {
            q.pushLinear.zero();
            q.pushAngular.zero();
        }
    }

    /** Whether the ship got where it is some other way than moving (a teleport, a dimension change). */
    private static boolean teleported(CamafyForceQueue q, Vector3dc pos, Vector3dc v, double dt) {
        double ex = q.prevPos.x + 0.5 * (q.prevRawV.x + v.x()) * dt;
        double ey = q.prevPos.y + 0.5 * (q.prevRawV.y + v.y()) * dt;
        double ez = q.prevPos.z + 0.5 * (q.prevRawV.z + v.z()) * dt;
        double dx = pos.x() - ex, dy = pos.y() - ey, dz = pos.z() - ez;
        double off = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return !(off <= TELEPORT_SLACK + q.prevRawV.distance(v) * dt);
    }

    private static void judge(CamafyForceQueue q, PhysShip ship, double dt, boolean reported, boolean inReach,
                              Vector3d v, Vector3d w) {
        double mass = ship.getMass();
        if (!(mass > 0.0) || !Double.isFinite(mass) || !finite(v) || !finite(w)) return;
        double margin = Math.max(0.0, CamafyConfig.contactGovernorMarginMps());
        Matrix3d inertia = worldInertia(ship);
        Matrix3d inverse = Math.abs(inertia.determinant()) > 1.0e-30 ? new Matrix3d(inertia).invert() : null;

        // the motion what mods applied through Camafy would have left on its own: deliberate, not a contact's
        Vector3d creditV = new Vector3d(q.pushLinear).div(mass).add(q.prevV);
        Vector3d creditW = new Vector3d(q.prevW);
        if (inverse != null) creditW.add(inverse.transform(new Vector3d(q.pushAngular)));
        if (!finite(creditV) || !finite(creditW)) return;
        double creditSpeed = creditV.length(), creditSpin = creditW.length();
        double spinMargin = margin / Math.max(MIN_RADIUS, q.hullRadius);

        double speed = v.length(), spin = w.length();
        double spinEnergy = spinEnergy(inertia, w);
        double energy = 0.5 * mass * speed * speed + spinEnergy;
        // what gaining the spin margin costs about the axis it now turns on
        double axisMoment = spin > 1.0e-9 ? 2.0 * spinEnergy / (spin * spin) : 0.0;
        double allowedEnergy = 0.5 * mass * creditSpeed * creditSpeed + spinEnergy(inertia, creditW)
                + 0.5 * mass * ((creditSpeed + margin) * (creditSpeed + margin) - creditSpeed * creditSpeed)
                + 0.5 * axisMoment * ((creditSpin + spinMargin) * (creditSpin + spinMargin) - creditSpin * creditSpin);
        // Another ship that could have reached it may hand it its own energy (a rotor striking a raft): the pair,
        // not this ship alone, may not gain, so that energy joins the budget and only the energy rule is left.
        double shared = 0.0;
        for (CamafyForceQueue other : q.neighbours) {
            double e = other.lastEnergy;
            if (e > 0.0 && Double.isFinite(e)) shared += e;
        }
        allowedEnergy += shared;
        double allowedSpeed = shared > 0.0 ? Double.POSITIVE_INFINITY : creditSpeed + margin;
        if (speed <= allowedSpeed + SPEED_SLACK && energy <= allowedEnergy * (1.0 + 1.0e-9) + 1.0e-9) return;

        Vector3d targetV = new Vector3d(v);
        Vector3d targetW = new Vector3d(w);
        if (speed > allowedSpeed) targetV.mul(allowedSpeed / speed);
        double after = 0.5 * mass * targetV.lengthSquared() + spinEnergy(inertia, targetW);
        if (after > allowedEnergy && after > 0.0) {
            double k = Math.sqrt(Math.max(0.0, allowedEnergy) / after);
            targetV.mul(k);
            targetW.mul(k);
        }
        Vector3d force = new Vector3d(targetV).sub(v).mul(mass / dt);
        Vector3d torque = inertia.transform(new Vector3d(targetW).sub(w)).div(dt);
        if (finite(force) && force.lengthSquared() > 0.0) ship.applyWorldForceToBodyPos(force, new Vector3d());
        if (finite(torque) && torque.lengthSquared() > 0.0) ship.applyWorldTorque(torque);
        long now = System.nanoTime();
        if (q.governorLoggedAt == 0L || now - q.governorLoggedAt > 1_000_000_000L) {
            q.governorLoggedAt = now;
            String what = reported ? "a collision VS reported" : "";
            if (inReach) what += (reported ? "; " : "") + "in reach of " + q.reachLabel;
            if (q.pushLinear.lengthSquared() > 0.0 || q.pushAngular.lengthSquared() > 0.0) what += "; Camafy pushes credited";
            Camafy.LOGGER.warn(String.format(Locale.ROOT,
                    "[Camafy] ship %d: a contact (%s) left it with more energy than it had: speed %.2f -> %.2f m/s (allowed %.2f), "
                            + "spin %.2f -> %.2f rad/s, energy %.0f J (allowed %.0f J); taken back to %.2f m/s, %.2f rad/s",
                    ship.getId(), what, q.prevV.length(), speed, allowedSpeed, q.prevW.length(), spin, energy, allowedEnergy,
                    targetV.length(), targetW.length()));
        }
        v.set(targetV);
        w.set(targetW);
    }

    /** The physics-side inertia tensor in world axes (VS's physics body's: a scaled ship's is already scaled). */
    private static Matrix3d worldInertia(PhysShip ship) {
        Quaterniondc rotation = ship.getTransform().getShipToWorldRotation();
        Matrix3d r = rotation.get(new Matrix3d());
        Matrix3d local = new Matrix3d(ship.getMomentOfInertia());
        return new Matrix3d(r).mul(local).mul(new Matrix3d(r).transpose());
    }

    private static double spinEnergy(Matrix3d inertia, Vector3dc w) {
        Vector3d iw = inertia.transform(new Vector3d(w));
        return Math.max(0.0, 0.5 * iw.dot(w));
    }

    private static boolean finite(Vector3dc v) {
        return Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z());
    }

    /** Server thread: VS's collision events must be heard for contacts to be judged. */
    static void ensureListening() {
        if (!CamafyConfig.contactGovernor()) return;
        try {
            CollisionBridge.listen();
        } catch (Throwable t) {
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:governor-listen",
                    "Camafy can't hear Valkyrien Skies' collisions; its contact governor judges only ships in reach of something: {}",
                    t.toString());
        }
    }
}
