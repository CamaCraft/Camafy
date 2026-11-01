package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Pushing Valkyrien Skies ships, for every mod through <b>one</b> physics hook. Each loaded
 * server ship carries a single Camafy attachment that VS calls on its physics thread; queued
 * impulses, continuous forces and {@link PhysicsHook}s all run from there. Mods no longer
 * register their own attachments or physics-tick listeners, so they can't clash over them.
 *
 * <p>Server side only. Call the queueing methods from the server thread; they are thread-safe
 * against the physics thread. Every method is a no-op returning false without VS, for an
 * unknown or unloaded ship, or once the force support has been switched off by a failure.
 *
 * <p>Timing: VS steps physics several times per game tick (60 Hz by default). A one-shot
 * impulse is delivered as a force over exactly one physics step (F = J / dt) at the next step;
 * a continuous force is applied on every step until it expires or is cleared. Forces are in
 * world axes. Points given in world space are taken into ship space when queued, so they stay
 * on the same spot of the hull. Static ships ignore forces.
 */
public final class ShipForces {
    /** {@code ttlTicks} value: keep the force until it is cleared (or the ship unloads). */
    public static final int UNTIL_CLEARED = 0;

    private ShipForces() {}

    /** Whether ship forces work in this session. */
    public static boolean available() {
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return false;
        try {
            return b.forcesReady();
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
            return false;
        }
    }

    /**
     * Queues an impulse (newton-seconds, world axes) at a world point, or at the centre of mass
     * (no spin) when {@code worldPoint} is null. A hook striking a hull, a jump off a deck.
     */
    public static boolean applyImpulse(ServerLevel level, long shipId, Vec3 impulse, @Nullable Vec3 worldPoint) {
        return queueImpulse(level, shipId, impulse, worldPoint, false);
    }

    /** As {@link #applyImpulse}, at a ship-space point (e.g. where a rope is tied to the hull). */
    public static boolean applyImpulseAtShipPos(ServerLevel level, long shipId, Vec3 impulse, Vec3 shipPos) {
        return queueImpulse(level, shipId, impulse, Objects.requireNonNull(shipPos, "shipPos"), true);
    }

    /** Queues an angular impulse (newton-metre-seconds, world axes). */
    public static boolean applyAngularImpulse(ServerLevel level, long shipId, Vec3 angularImpulse) {
        Objects.requireNonNull(level, "level");
        if (!finite(angularImpulse)) return false;
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return false;
        try {
            return b.queueAngularImpulse(level, shipId, angularImpulse);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
            return false;
        }
    }

    /**
     * Takes all of the ship's motion (speed and spin) out at the first physics step it moves in: a ship let go of after
     * being static starts at rest ({@code valkyrienSkies.unfrozenShipsStartAtRest}). Valkyrien Skies 2.4.11 only; false
     * elsewhere or when the ship isn't loaded. @since 0.1.63
     */
    public static boolean stop(ServerLevel level, long shipId) {
        Objects.requireNonNull(level, "level");
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return false;
        try {
            return b.queueStop(level, shipId);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
            return false;
        }
    }

    /**
     * Removes {@code fraction} (0..1) of the ship's angular momentum at the next physics step. A
     * pull at an off-centre point with nothing bleeding off spin pumps it up until the ship
     * tumbles; damping a little each tick the pull acts turns that into a settled hang.
     */
    public static boolean dampSpin(ServerLevel level, long shipId, double fraction) {
        Objects.requireNonNull(level, "level");
        if (!(fraction > 0.0)) return false;
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return false;
        try {
            return b.queueSpinDamping(level, shipId, Math.min(1.0, fraction));
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
            return false;
        }
    }

    /**
     * Sets the continuous force {@code key} contributes to a ship, replacing whatever that key
     * set before: applied on every physics step until {@code ttlTicks} game ticks pass without
     * it being set again ({@link #UNTIL_CLEARED} for no expiry), until {@link #clearContinuous},
     * or until the ship unloads. Refresh-every-tick callers (weight on a deck) should pass a
     * small ttl such as 2, so a force can never outlive whatever stopped refreshing it.
     *
     * @param key owner of the force, e.g. {@code weightrs:standing}; one force set per key per ship
     */
    public static boolean setContinuous(ServerLevel level, long shipId, ResourceLocation key, Vec3 force,
                                        @Nullable Vec3 worldPoint, int ttlTicks) {
        return setContinuous(level, shipId, key, List.of(new PointForce(force, worldPoint)), ttlTicks);
    }

    /** As {@link #setContinuous(ServerLevel, long, ResourceLocation, Vec3, Vec3, int)}, several forces at once. */
    public static boolean setContinuous(ServerLevel level, long shipId, ResourceLocation key, List<PointForce> forces,
                                        int ttlTicks) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(forces, "forces");
        for (PointForce force : forces) Objects.requireNonNull(force, "forces contains null");
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return false;
        try {
            if (forces.isEmpty()) {
                b.clearContinuous(level, shipId, key);
                return true;
            }
            return b.setContinuous(level, shipId, key, forces, ttlTicks);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
            return false;
        }
    }

    /** Stops the continuous force {@code key} sets on one ship. */
    public static void clearContinuous(ServerLevel level, long shipId, ResourceLocation key) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(key, "key");
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return;
        try {
            b.clearContinuous(level, shipId, key);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
        }
    }

    /** Stops the continuous forces {@code key} sets on every loaded ship. */
    public static void clearContinuous(ResourceLocation key) {
        Objects.requireNonNull(key, "key");
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return;
        try {
            b.clearContinuousEverywhere(key);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
        }
    }

    /**
     * Runs {@code hook} on the physics thread for every loaded server ship, every physics step,
     * replacing any hook registered under the same key. Register once (common setup); it stays
     * for the whole game session. See {@link PhysicsHook} for the rules.
     */
    public static void registerHook(ResourceLocation key, PhysicsHook hook) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(hook, "hook");
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return;
        try {
            b.registerHook(key, hook);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
        }
    }

    public static void unregisterHook(ResourceLocation key) {
        Objects.requireNonNull(key, "key");
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return;
        try {
            b.unregisterHook(key);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
        }
    }

    /** Registers the shared attachment with VS. Called once from common setup by {@link CamafyVs}. */
    static void setup() {
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return;
        try {
            if (b.setupForces()) {
                Camafy.LOGGER.info("Camafy: Valkyrien Skies ship force hook registered");
            } else {
                Camafy.LOGGER.warn("Camafy: Valkyrien Skies refused Camafy's ship force hook; ship forces are disabled");
            }
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
        }
    }

    private static boolean queueImpulse(ServerLevel level, long shipId, Vec3 impulse, @Nullable Vec3 point,
                                        boolean pointInShip) {
        Objects.requireNonNull(level, "level");
        if (!finite(impulse) || (point != null && !finite(point))) return false;
        VsBackend b = VsSupport.ready(VsSupport.FORCES);
        if (b == null) return false;
        try {
            return b.queueImpulse(level, shipId, impulse, point, pointInShip);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.FORCES, t);
            return false;
        }
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
