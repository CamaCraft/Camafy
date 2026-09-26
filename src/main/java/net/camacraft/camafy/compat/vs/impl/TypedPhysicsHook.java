package net.camacraft.camafy.compat.vs.impl;

import org.valkyrienskies.core.api.ships.PhysShip;
import org.valkyrienskies.core.api.world.PhysLevel;

/**
 * The typed-tier twin of the facade's {@code PhysicsHook}: the raw physics ship and level,
 * for mods that hard-depend on VS. Runs on the physics thread for every loaded server ship,
 * every physics step (see {@link VsTyped#registerPhysicsHook}).
 *
 * <p>VS keeps the force and torque vectors you pass to {@code PhysShip.apply*} by reference
 * until the step ends: always pass a fresh vector, never a reused scratch one. It also throws
 * on non-finite vectors, so check them first.
 */
@FunctionalInterface
public interface TypedPhysicsHook {
    /**
     * @param ship  the ship being stepped (live transform and velocity)
     * @param level its physics world, for looking up other ships by id
     * @param dt    the physics step, seconds
     */
    void onPhysicsTick(PhysShip ship, PhysLevel level, double dt);
}
