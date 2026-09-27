package net.camacraft.camafy.physics;

import net.minecraft.world.entity.Entity;

/**
 * A mod's standing answer to "which parts of this entity's physics do you own right now?"
 * Registered once with {@link PhysicsOwnership#register}.
 *
 * <p>It is asked on the server and client threads every tick for every simulated entity, so it
 * must be read-only, allocation-free and cheap: {@code instanceof} checks and field reads, no world
 * queries. Never touch server-only state from the client thread (in singleplayer both run in the
 * same JVM). A claim that throws is switched off for the session and logged once.
 */
@FunctionalInterface
public interface PhysicsClaim {
    /** The {@link PhysicsAspect} bits this mod owns for {@code entity} right now; 0 for none. */
    int claims(Entity entity);
}
