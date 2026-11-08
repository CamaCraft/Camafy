package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.joml.Vector3d;
import org.valkyrienskies.core.api.ships.PhysShip;
import org.valkyrienskies.core.api.ships.ShipPhysicsListener;
import org.valkyrienskies.core.api.world.PhysLevel;

import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Camafy's one ship attachment: every loaded server ship gets one as it loads, and VS calls it
 * on its physics thread every physics step. It applies what mods queued through
 * {@code ShipForces} and runs the registered physics hooks, so no mod needs an attachment or
 * physics listener of its own.
 *
 * <p><b>Why these details.</b> The class is final because VS 2.4.11 refuses to register a
 * non-final attachment class (and {@code setAttachment} then throws). It is registered with
 * the transient serializer: nothing here is saved, and the state dies with the ship object when
 * the ship unloads. VS 2.4.11 dispatches through the three-argument {@code physTick}, which
 * carries the step length; the two-argument one is kept for callers that use it.
 *
 * <p><b>Threads.</b> The server thread queues (lock-free queue, copy-on-write array under a
 * lock); the physics thread drains. Anything thrown on the physics thread is caught: an
 * exception escaping into VS's physics loop could stall physics for everyone.
 */
public final class CamafyForceQueue implements ShipPhysicsListener {
    static final String KEY = "camafy:force_queue";

    private static final double DEFAULT_DT = 1.0 / 60.0;
    /** One-shots queued faster than physics drains them beyond this are dropped. */
    private static final int MAX_PENDING = 1024;
    /** One-shots older than this many game ticks when physics gets to them are dropped. */
    private static final int STALE_TICKS = 100;
    /** Values per force in {@link Continuous#forces}: fx, fy, fz, px, py, pz, hasPoint. */
    static final int STRIDE = 7;

    /** Set when the physics side threw: Camafy stops touching ships for the session. */
    private static volatile boolean broken;
    /** Set when the scaled-ship fixes or the contact governor threw: those stop for the session. */
    private static volatile boolean safetyBroken;

    private static final Continuous[] NONE = new Continuous[0];

    private final ConcurrentLinkedQueue<OneShot> pending = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingCount = new AtomicInteger();
    private volatile Continuous[] continuous = NONE;
    /** Physics thread only. */
    private final PhysBodyImpl body = new PhysBodyImpl(this);

    // ---- ScaledShipPhysics / ContactGovernor state (physics thread, except what the server tick sets) ----
    /** Whether this ship's VS linear drag is switched off (it is scaled below 1). */
    boolean vsDragOff;
    /** The ship's shipyard box (blocks), refreshed by the server thread for scaled ships. */
    volatile double hullX = 1.0, hullY = 1.0, hullZ = 1.0;
    /**
     * What was applied to the ship as forces in the step being judged, by anyone (mods through Camafy or straight
     * to VS, VS's own aerodynamics; {@link ForceLedger}): the impulse (N s) and the angular impulse about the centre
     * of mass (N m s), world axes. Deliberate work, credited to the step instead of judged.
     */
    final org.joml.Vector3d pushLinear = new org.joml.Vector3d();
    final org.joml.Vector3d pushAngular = new org.joml.Vector3d();
    /** Whether prevV, prevW and prevPos hold the motion the last step started with. */
    boolean governorPrimed;
    final org.joml.Vector3d prevV = new org.joml.Vector3d();
    final org.joml.Vector3d prevW = new org.joml.Vector3d();
    final org.joml.Vector3d prevPos = new org.joml.Vector3d();
    /** The velocity the last step really started with, before any correction: what moved the ship in that step. */
    final org.joml.Vector3d prevRawV = new org.joml.Vector3d();
    /** Debug only: judged steps still to log after a correction. */
    int debugSteps;
    /** Whether the governor switched VS's fluid drag off for this step (ContactGovernor; back on next step). */
    boolean fluidDragSuspended;
    long governorLoggedAt;
    /** Set by the server thread (ContactProximity): the ship is in reach of something until this game tick. */
    volatile long inReachUntilTick = Long.MIN_VALUE;
    /** Set by the server thread: what it was in reach of (terrain, ship 12), for the governor's log. */
    volatile String reachLabel = "";
    /** Set by the server thread: the ships that could reach this one before the next check (their queues). */
    volatile CamafyForceQueue[] neighbours = new CamafyForceQueue[0];
    /** Set by the server thread: the farthest point of the hull from its centre of mass (m, at its scale); 0 = unknown. */
    volatile double hullRadius;
    /** This ship's kinetic energy (J) as its last step started, for neighbours' energy budgets. */
    volatile double lastEnergy;
    /** Set by the server thread: Valkyrien Skies holds the ship with a joint (a bearing, a hinge, glue): not judged. */
    volatile boolean jointed;
    /** The last steps of the ship, for the spin watch ({@link SpinTrace}): written by the physics thread, read by the server. */
    volatile double[] trace;
    volatile int traceAt;
    /** The torque (N m, world axes, about the centre of mass) Camafy itself applied in the step so far (physics thread). */
    final org.joml.Vector3d ownTorque = new org.joml.Vector3d();

    static boolean broken() {
        return broken;
    }

    // ---- server thread -----------------------------------------------------------------------

    /** A one-shot for the next physics step. */
    record OneShot(int kind, double x, double y, double z, boolean hasPoint, double px, double py, double pz,
                   long tick) {
        static final int IMPULSE = 0;
        static final int ANGULAR_IMPULSE = 1;
        static final int DAMP_SPIN = 2;
        /** All motion out, at the first step the body isn't static (kept queued while it still is). @since 0.1.63 */
        static final int STOP = 3;
    }

    /** One key's continuous forces; immutable once published. */
    record Continuous(ResourceLocation key, double[] forces, long expiresAt) {}

    boolean offer(OneShot shot) {
        if (pendingCount.incrementAndGet() > MAX_PENDING) {
            pendingCount.decrementAndGet();
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:force-queue-full",
                    "Camafy: more than {} ship impulses queued before physics ran; extra ones are dropped", MAX_PENDING);
            return false;
        }
        pending.add(shot);
        return true;
    }

    /** The keys of the continuous forces set on the ship, for the log. */
    String continuousKeys() {
        StringBuilder out = new StringBuilder();
        for (Continuous c : continuous) out.append(out.length() == 0 ? "" : ", ").append(c.key());
        return out.length() == 0 ? "none" : out.toString();
    }

    /** A force Camafy applied at a ship-space point: its torque about the centre of mass, for the trace. */
    void countTorque(PhysShip ship, Vector3d force, Vector3d shipPos) {
        if (SpinTrace.ON) ownTorque.add(ScaledShipPhysics.worldArm(ship, shipPos).cross(force));
    }

    synchronized void put(ResourceLocation key, double[] forces, long expiresAt) {
        Continuous entry = new Continuous(key, forces, expiresAt);
        Continuous[] current = continuous;
        for (int i = 0; i < current.length; i++) {
            if (current[i].key().equals(key)) {
                Continuous[] next = current.clone();
                next[i] = entry;
                continuous = next;
                return;
            }
        }
        Continuous[] next = Arrays.copyOf(current, current.length + 1);
        next[current.length] = entry;
        continuous = next;
    }

    synchronized void remove(ResourceLocation key) {
        Continuous[] current = continuous;
        int kept = 0;
        Continuous[] next = new Continuous[current.length];
        for (Continuous c : current) {
            if (!c.key().equals(key)) next[kept++] = c;
        }
        if (kept != current.length) continuous = kept == 0 ? NONE : Arrays.copyOf(next, kept);
    }

    private synchronized void purgeExpired(long now) {
        Continuous[] current = continuous;
        int kept = 0;
        Continuous[] next = new Continuous[current.length];
        for (Continuous c : current) {
            if (c.expiresAt() >= now) next[kept++] = c;
        }
        if (kept != current.length) continuous = kept == 0 ? NONE : Arrays.copyOf(next, kept);
    }

    /** The server's game tick, readable from the physics thread (at worst a tick stale). */
    static long gameTick() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? 0L : server.getTickCount();
    }

    // ---- physics thread ----------------------------------------------------------------------

    @Override
    public void physTick(PhysShip ship, PhysLevel level) {
        physTick(ship, level, DEFAULT_DT);
    }

    @Override
    public void physTick(PhysShip ship, PhysLevel level, double delta) {
        if (broken) return;
        try {
            step(ship, level, delta > 1.0e-4 && delta < 0.25 ? delta : DEFAULT_DT);
        } catch (Throwable t) {
            // Only VS (or Camafy's use of it) can get here: hooks' own failures are handled per
            // hook and every vector is validated. Stop touching ships rather than risk
            // throwing into VS's physics loop every step.
            broken = true;
            Camafy.LOGGER.error("Camafy's ship force hook failed on the physics thread; ship forces are off for this session",
                    t instanceof PhysBodyImpl.VsFailure vs ? vs.getCause() : t);
        } finally {
            body.unbind();
        }
    }

    private void step(PhysShip ship, PhysLevel level, double dt) {
        // first, before anything here moves it: how fast a contact VS reports after this step met (CollisionBridge)
        StepMotion.record(ship);
        // the step that just ended, judged before anything here acts on this one; neither may take the queue down
        if (!safetyBroken) {
            try {
                ContactGovernor.step(this, ship, dt);
                ScaledShipPhysics.step(this, ship, level, dt);
            } catch (PhysBodyImpl.VsFailure vs) {
                throw vs;
            } catch (Throwable t) {
                safetyBroken = true;
                Camafy.LOGGER.error("Camafy's scaled-ship fixes and contact governor failed on the physics thread; they are off "
                        + "for this session (ship forces stay on)", t);
            }
        }
        Continuous[] forces = continuous;
        boolean hasPending = pendingCount.get() > 0;
        ForceHooks.Entry[] hooks = ForceHooks.snapshot();
        if (forces.length == 0 && !hasPending && hooks.length == 0) return;

        long now = gameTick();
        if (forces.length > 0) applyContinuous(ship, forces, now, dt);
        if (hasPending) drain(ship, level, dt, now);
        if (hooks.length > 0) {
            body.bind(ship, level, dt);
            for (ForceHooks.Entry hook : hooks) {
                try {
                    hook.run(body, ship, level, dt);
                } catch (PhysBodyImpl.VsFailure vs) {
                    throw vs; // VS broke underneath the hook: not the hook's fault
                } catch (Throwable t) {
                    ForceHooks.failed(hook, t);
                }
            }
        }
    }

    private void applyContinuous(PhysShip ship, Continuous[] forces, long now, double dt) {
        boolean expired = false;
        for (Continuous c : forces) {
            if (c.expiresAt() < now) {
                expired = true;
                continue;
            }
            double[] f = c.forces();
            for (int i = 0; i + STRIDE <= f.length; i += STRIDE) {
                // fresh vectors: VS keeps these by reference until the step ends
                // (the values were checked finite when they were set)
                Vector3d force = new Vector3d(f[i], f[i + 1], f[i + 2]);
                if (f[i + 6] != 0.0) {
                    Vector3d at = new Vector3d(f[i + 3], f[i + 4], f[i + 5]);
                    ScaledShipPhysics.applyAtShipPos(ship, force, at);
                    countTorque(ship, force, at);
                } else {
                    ship.applyWorldForceToBodyPos(force, new Vector3d()); // body origin = centre of mass
                }
            }
        }
        if (expired) purgeExpired(now);
    }

    /**
     * Applies the queued one-shots. Every vector VS receives is checked finite first: J / dt of
     * a huge (but finite) impulse can overflow, and VS throws on a non-finite vector. Spin
     * damping requests compound (two halvings keep a quarter) and are applied once, from the
     * momentum at the start of the step, so they can never reverse the spin.
     */
    private void drain(PhysShip ship, PhysLevel level, double dt, long now) {
        double keepSpin = 1.0;
        boolean stop = false;
        java.util.List<OneShot> later = null;
        OneShot shot;
        while ((shot = pending.poll()) != null) {
            pendingCount.decrementAndGet();
            if (now - shot.tick() > STALE_TICKS) continue;
            switch (shot.kind()) {
                case OneShot.IMPULSE -> {
                    // an impulse delivered as a force over exactly this one physics step
                    Vector3d force = new Vector3d(shot.x() / dt, shot.y() / dt, shot.z() / dt);
                    if (!PhysBodyImpl.finite(force, "impulse")) continue;
                    if (shot.hasPoint()) {
                        Vector3d at = new Vector3d(shot.px(), shot.py(), shot.pz());
                        ScaledShipPhysics.applyAtShipPos(ship, force, at);
                        countTorque(ship, force, at);
                    } else {
                        ship.applyWorldForceToBodyPos(force, new Vector3d()); // body origin = centre of mass
                    }
                }
                case OneShot.ANGULAR_IMPULSE -> {
                    Vector3d torque = new Vector3d(shot.x() / dt, shot.y() / dt, shot.z() / dt);
                    if (PhysBodyImpl.finite(torque, "angular impulse")) {
                        ship.applyWorldTorque(torque);
                        ownTorque.add(torque);
                    }
                }
                case OneShot.DAMP_SPIN -> keepSpin *= 1.0 - Math.max(0.0, Math.min(1.0, shot.x()));
                case OneShot.STOP -> {
                    // VS gives a static ship its old motion back on the step it moves again: wait for that step
                    if (ship.isStatic()) {
                        if (later == null) later = new java.util.ArrayList<>(1);
                        later.add(shot);
                    } else {
                        stop = true;
                        keepSpin = 0.0;
                        // once more on the next step, for whatever VS hands back after this one
                        if (shot.x() > 1.0) {
                            if (later == null) later = new java.util.ArrayList<>(1);
                            later.add(new OneShot(OneShot.STOP, shot.x() - 1.0, 0.0, 0.0, false, 0.0, 0.0, 0.0, shot.tick()));
                        }
                    }
                }
                default -> {
                }
            }
        }
        if (later != null) {
            for (OneShot again : later) offer(again);
        }
        if (stop) {
            double mass = ship.getMass();
            org.joml.Vector3dc v = ship.getVelocity();
            if (mass > 0.0 && Double.isFinite(mass) && v.lengthSquared() > 1.0e-12) {
                Vector3d force = new Vector3d(v).mul(-mass / dt);
                if (PhysBodyImpl.finite(force, "stop")) ship.applyWorldForceToBodyPos(force, new Vector3d());
            }
        }
        if (keepSpin < 1.0) {
            Vector3d momentum = body.bind(ship, level).angularMomentum(new Vector3d());
            if (momentum.lengthSquared() > 1.0e-12) {
                Vector3d torque = momentum.mul(-(1.0 - keepSpin) / dt);
                if (PhysBodyImpl.finite(torque, "spin damping")) {
                    ship.applyWorldTorque(torque);
                    ownTorque.add(torque);
                }
            }
        }
    }
}
