package net.camacraft.camafy.compat.vs;

/**
 * Code that runs on VS's physics thread, once per physics tick for every loaded server ship,
 * through Camafy's single force hook (see {@link ShipForces#registerHook}). Use it for forces
 * that must follow the ship's <em>live</em> state: a force computed once per game tick and
 * held for the several physics ticks in between lags the motion and pumps energy in.
 *
 * <p>Runs on the physics thread: touch only the {@link PhysBody} and your own thread-safe
 * state, never the level. Keep it cheap (it runs about 60 times a second per ship) and return
 * straight away for ships you don't care about. If it throws, it is logged once and removed.
 */
@FunctionalInterface
public interface PhysicsHook {
    /**
     * @param ship the ship being stepped
     * @param dt   the physics step, seconds
     */
    void onPhysicsTick(PhysBody ship, double dt);
}
