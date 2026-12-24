package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.util.log.LogOnce;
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
 * ship's or of the terrain's surface (a fluid's surface counts: VS's fluid drag is a contact too) at one of the
 * last two server ticks ({@link ContactProximity}). A ship in free flight is never judged, whatever its speed,
 * acceleration or spin: ships driven by thrusters (Zero Point) legitimately go very fast and accelerate hard. Nor
 * is the step after a teleport, nor a ship Valkyrien Skies holds with a joint (a Clockwork bearing's rotor, a hinge,
 * a rope, glue): a joint's drive turns and pulls its ship with work VS queues as no force, so its gains can't be told
 * from a contact's. Judging them, the governor took a rotor driven at 256 RPM on a bearing on the ground back to
 * 25 rad/s every step while the bearing drove it back to 26.8, forever (dropping every other force queued for it each
 * step, and logging once a second: the owner's ship 53, 2026-10-11); since 0.1.37 they aren't judged.
 *
 * <p><b>Every force is credited, not judged.</b> Whatever was applied to the ship as a force in the step, by any
 * mod (VMod's physgun, thrusters, a test rig, Camafy's {@code ShipForces} and so Full Stop's responses) or by VS
 * itself (its aerodynamic drag and lift), is read from VS's force queues ({@link ForceLedger}) and summed into one
 * impulse and one angular impulse; the step is judged against the motion those alone would have left. What is
 * judged is what VS's engine adds natively: its contact solver, joints, buoyancy and fluid drag. Before 0.1.19 only
 * forces applied through Camafy were credited, so the governor fought VMod's physgun pulling a ship through lava
 * (2026-10-01).
 *
 * <p><b>The rule</b> ({@code valkyrienSkies.contactGovernorMarginMps}, M, default 10 m/s; r is the hull's
 * radius, its farthest point from the centre of mass): after a contact step the ship's speed may be at most the
 * credited speed plus M, and its kinetic energy at most the credited energy plus what gaining M in speed and
 * M / r in spin (its rim M faster) would be worth. So a contact may turn motion into spin and back, buoyancy may
 * lift, but nothing adds energy beyond that. When another ship could have reached it, that ship's energy joins the
 * budget (a rotor striking a raft hands the raft its own energy) and only the energy rule applies.
 *
 * <p><b>Fluid drag that overshoots.</b> VS works out the drag of a dense fluid explicitly: once a hull moves fast
 * enough through lava (about 40 m/s for a 3x3 raft) a step's drag takes out more than the whole motion and throws
 * the ship back faster than it came, and every step after more so (measured: a raft shoved into a lava pool's floor
 * by a physgun reached 29,000 m/s with nothing else acting). A step that reversed the motion and made it faster,
 * in a fluid, is that: the share of the motion the drag took out, R (above 2), is in the numbers, and the stable
 * answer the drag should have given, the motion over 1 + R, is set instead. VS's own drag is never switched off.
 *
 * <p><b>Taking it back.</b> The ship's next step is made to end at the allowed motion: where VS drains its force
 * queues ({@link ForceLedger}), everything queued for that step is replaced by the one force that gets there, and
 * VS's fluid drag sits that step out. VS works out a step's drag from the motion the step starts with, the one being
 * taken back: a correcting force added on top of it overshot (a raft held in lava swung to 300 m/s, a kicked raft
 * taken back from 1000 m/s ended up going 138 m/s the other way), and VS's switch for its linear drag doesn't act
 * within the step. Setting the velocity on VS's body directly was tried too and doesn't hold. Logged once a second
 * per ship.
 *
 * <p>It is a backstop, not the fix for the quarter-scale launch: that was Valkyrien Skies' air drag on scaled
 * ships, which adds its energy in free flight too ({@link ScaledShipPhysics} replaces it).
 *
 * <p>Physics thread only, except {@link #mark} (VS's collision listener, the same thread right after a step).
 */
public final class ContactGovernor {
    /** Changes smaller than this (m/s) aren't worth a correction. */
    private static final double SPEED_SLACK = 1.0e-3;
    /** The smallest hull radius the spin margin assumes (m), so a small or unmeasured hull isn't held too tight. */
    private static final double MIN_RADIUS = 0.5;
    /** A ship that moved this much (m) further than its velocity carried it was teleported: that step isn't judged. */
    private static final double TELEPORT_SLACK = 2.0;
    /** A fluid step is an overshoot only if it reversed the motion and came out at least this much faster (m/s). */
    private static final double OVERSHOOT_SLACK = 0.5;
    /** -Dcamafy.debug.governor=true: every judged step of a ship corrected in its last 30 steps is logged. */
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debug.governor");
    /** -Dcamafy.governorJudgesJointedShips=true: ships held by joints are judged too (before 0.1.37). */
    static final boolean JUDGE_JOINTED_SHIPS = Boolean.getBoolean("camafy.governorJudgesJointedShips");
    /** Ships VS reported a collision for since their last step. */
    private static final Set<Long> TOUCHED = ConcurrentHashMap.newKeySet();

    /** The motion a teleport gives a ship, until the physics step that carries it out (0.1.167). */
    private static final java.util.Map<Long, Commanded> COMMANDED = new ConcurrentHashMap<>();
    /** How long a teleport may wait for its step (ns). */
    private static final long COMMAND_WAIT_NS = 1_000_000_000L;
    /** How far (m/s) the step's speed may be from the commanded one: a step of gravity and drag. */
    private static final double COMMAND_SLACK = 1.0;

    private record Commanded(Vector3d v, long until) {}

    private ContactGovernor() {}

    /**
     * Server thread: VS was told to teleport a ship and give it this velocity ({@code /vs teleport}, a mod): the step that
     * starts with it isn't judged, or the speed is taken for a contact's work and taken back beside another ship or the ground.
     */
    public static void commanded(long ship, Vector3dc v) {
        if (v == null || !finite(v) || !(v.lengthSquared() > 1.0)) return;
        COMMANDED.put(ship, new Commanded(new Vector3d(v), System.nanoTime() + COMMAND_WAIT_NS));
    }

    /** Physics thread: whether the ship has just got the velocity it was told to have. */
    private static boolean gotCommanded(long ship, Vector3dc v) {
        if (COMMANDED.isEmpty()) return false;
        Commanded c = COMMANDED.get(ship);
        if (c == null) return false;
        boolean got = c.v.distance(v) <= COMMAND_SLACK;
        if (got || System.nanoTime() - c.until > 0) COMMANDED.remove(ship, c);
        return got;
    }

    /** VS's collision listener: these bodies touched something in the step that just ran. */
    static void mark(long idA, long idB) {
        TOUCHED.add(idA);
        TOUCHED.add(idB);
    }

    static void clear() {
        TOUCHED.clear();
        COMMANDED.clear();
    }

    /** Whether the governor runs at all: switched on, VS 2.4.11 (whose force queues it reads), the ledger working. */
    private static boolean active() {
        if (!CamafyConfig.contactGovernor() || !ScaledShipPhysics.VS_BUILD_MATCHES) return false;
        return ForceLedger.working();
    }

    // ---- judging -------------------------------------------------------------------------------------------

    /**
     * Start of the ship's step: judges the step that just ended, takes back what a contact added, and remembers
     * the motion this step starts with.
     */
    static void step(CamafyForceQueue q, PhysShip ship, double dt) {
        boolean reported = TOUCHED.remove(ship.getId());
        boolean inReach = q.inReachUntilTick >= CamafyForceQueue.gameTick();
        // everything applied as a force in the step that just ended, by anyone (read whether or not it is judged,
        // so a record never outlives its step)
        double[] applied = ForceLedger.take(ship.getId());
        SpinTrace.record(q, ship, dt, applied);
        resumeDrag(q, ship);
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
            boolean commanded = gotCommanded(ship.getId(), rawV);
            if (!commanded && (reported || inReach) && !q.jointed && q.governorPrimed && applied != null && active()
                    && !teleported(q, pos, rawV, dt)) {
                q.pushLinear.set(applied[0], applied[1], applied[2]).mul(dt);
                q.pushAngular.set(applied[3], applied[4], applied[5]).mul(dt);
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

    /**
     * Whether the ship got where it is some other way than moving (a teleport, a dimension change): far from where
     * its motion would have carried it, with its speed no higher than before. A jump that comes with a much higher
     * speed is the physics going wrong (a step of exploding drag moves a ship further than its average speed says),
     * which is exactly what must be judged.
     */
    private static boolean teleported(CamafyForceQueue q, Vector3dc pos, Vector3dc v, double dt) {
        double ex = q.prevPos.x + 0.5 * (q.prevRawV.x + v.x()) * dt;
        double ey = q.prevPos.y + 0.5 * (q.prevRawV.y + v.y()) * dt;
        double ez = q.prevPos.z + 0.5 * (q.prevRawV.z + v.z()) * dt;
        double dx = pos.x() - ex, dy = pos.y() - ey, dz = pos.z() - ez;
        double off = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (off <= TELEPORT_SLACK + q.prevRawV.distance(v) * dt) return false;
        double margin = Math.max(0.0, CamafyConfig.contactGovernorMarginMps());
        return v.length() <= q.prevRawV.length() + margin;
    }

    private static void judge(CamafyForceQueue q, PhysShip ship, double dt, boolean reported, boolean inReach,
                              Vector3d v, Vector3d w) {
        double mass = ship.getMass();
        if (!(mass > 0.0) || !Double.isFinite(mass) || !finite(v) || !finite(w)) return;
        double margin = Math.max(0.0, CamafyConfig.contactGovernorMarginMps());
        Matrix3d inertia = worldInertia(ship);
        Matrix3d inverse = Math.abs(inertia.determinant()) > 1.0e-30 ? new Matrix3d(inertia).invert() : null;

        // the motion the step's forces would have left on their own: deliberate, not a contact's
        Vector3d creditV = new Vector3d(q.pushLinear).div(mass).add(q.prevV);
        Vector3d creditW = new Vector3d(q.prevW);
        if (inverse != null) creditW.add(inverse.transform(new Vector3d(q.pushAngular)));
        if (!finite(creditV) || !finite(creditW)) return;

        Vector3d fluidTarget = fluidOvershoot(ship, v, creditV);
        if (DEBUG && q.debugSteps > 0) {
            q.debugSteps--;
            Camafy.LOGGER.info(String.format(Locale.ROOT, "[Camafy] governor debug ship %d: prevV %s creditV %s v %s pushed %s",
                    ship.getId(), q.prevV.toString(java.text.NumberFormat.getNumberInstance(Locale.ROOT)),
                    creditV.toString(java.text.NumberFormat.getNumberInstance(Locale.ROOT)),
                    v.toString(java.text.NumberFormat.getNumberInstance(Locale.ROOT)),
                    q.pushLinear.toString(java.text.NumberFormat.getNumberInstance(Locale.ROOT))));
        }
        if (fluidTarget != null) {
            correct(q, ship, dt, mass, inertia, v, w, fluidTarget, new Vector3d(w), true, reported, inReach, 0.0, 0.0);
            return;
        }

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
        correct(q, ship, dt, mass, inertia, v, w, targetV, targetW, false, reported, inReach, allowedSpeed, allowedEnergy);
    }

    /**
     * A step in a fluid that reversed the motion and came out faster. VS applies the step's forces, then its fluid
     * drag on the motion they left (creditV, a along u), explicitly: the step ends at a * (1 - R) along u, R being
     * the share of the motion the drag took out, which grows with the speed. Past R = 2 the ship comes out faster
     * than it went in, and every step after more so; the stable answer the drag should have given is a / (1 + R)
     * along u. Returns that motion (the sideways part kept), or null when the step didn't overshoot (R up to 2 is a
     * reversal that dies out by itself: VS is left alone then).
     */
    private static Vector3d fluidOvershoot(PhysShip ship, Vector3dc v, Vector3dc creditV) {
        if (!(liquidOverlap(ship) > 0.0)) return null;
        double a = creditV.length();
        if (!(a > 1.0e-3)) return null;
        Vector3d u = new Vector3d(creditV).div(a);
        double b = v.dot(u);
        if (!(b < -(a + OVERSHOOT_SLACK))) return null;
        double share = 1.0 - b / a;
        Vector3d target = new Vector3d(v);
        target.fma(a / (1.0 + share) - target.dot(u), u);
        return finite(target) ? target : null;
    }

    private static double liquidOverlap(PhysShip ship) {
        try {
            double o = ship.getLiquidOverlap();
            return Double.isFinite(o) ? o : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    private static void correct(CamafyForceQueue q, PhysShip ship, double dt, double mass, Matrix3d inertia,
                                Vector3d v, Vector3d w, Vector3d targetV, Vector3d targetW, boolean fluid,
                                boolean reported, boolean inReach, double allowedSpeed, double allowedEnergy) {
        // The step about to run ends at the target: where VS drains its force queues, everything queued for it
        // (VS's own drag included, which it works out from the motion being taken back, and in lava alone threw a
        // held raft to 300 m/s) is replaced by the one force that gets there (ForceLedger). VS's fluid drag, which
        // its engine applies natively on top, sits this one step out.
        ForceLedger.target(ship.getId(), targetV, targetW, dt);
        suspendFluidDrag(q, ship);
        if (DEBUG) {
            q.debugSteps = 30;
            Camafy.LOGGER.info(String.format(Locale.ROOT, "[Camafy] governor debug ship %d: correcting %s -> %s",
                    ship.getId(), v.toString(java.text.NumberFormat.getNumberInstance(Locale.ROOT)),
                    targetV.toString(java.text.NumberFormat.getNumberInstance(Locale.ROOT))));
        }
        long now = System.nanoTime();
        if (q.governorLoggedAt == 0L || now - q.governorLoggedAt > 1_000_000_000L) {
            q.governorLoggedAt = now;
            String what = reported ? "a collision VS reported" : "";
            if (inReach) what += (reported ? "; " : "") + "in reach of " + q.reachLabel;
            if (q.pushLinear.lengthSquared() > 0.0 || q.pushAngular.lengthSquared() > 0.0) what += "; applied forces credited";
            if (fluid) {
                Camafy.LOGGER.warn(String.format(Locale.ROOT,
                        "[Camafy] ship %d: VS's fluid drag overshot (%s): %.2f m/s became %.2f m/s the other way; taken back to %.2f m/s",
                        ship.getId(), what, q.prevV.length(), v.length(), targetV.length()));
            } else {
                Camafy.LOGGER.warn(String.format(Locale.ROOT,
                        "[Camafy] ship %d: a contact (%s) left it with more energy than it had: speed %.2f -> %.2f m/s (allowed %.2f), "
                                + "spin %.2f -> %.2f rad/s, energy %.0f J (allowed %.0f J); taken back to %.2f m/s, %.2f rad/s",
                        ship.getId(), what, q.prevV.length(), v.length(), allowedSpeed, q.prevW.length(), w.length(),
                        0.5 * mass * v.lengthSquared() + spinEnergy(inertia, w), allowedEnergy,
                        targetV.length(), targetW.length()));
            }
        }
        v.set(targetV);
        w.set(targetW);
    }

    /** Switches VS's fluid drag off for the ship for this step. */
    private static void suspendFluidDrag(CamafyForceQueue q, PhysShip ship) {
        try {
            if (!q.fluidDragSuspended && ship.getDoFluidDrag()) {
                ship.setDoFluidDrag(false);
                q.fluidDragSuspended = true;
            }
        } catch (Throwable ignored) {
            // without it the correction is only less exact
        }
    }

    /** Start of the next step: the fluid drag a correction suspended is back. */
    private static void resumeDrag(CamafyForceQueue q, PhysShip ship) {
        if (q.fluidDragSuspended) {
            try {
                ship.setDoFluidDrag(true);
            } catch (Throwable ignored) {
            }
            q.fluidDragSuspended = false;
        }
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
