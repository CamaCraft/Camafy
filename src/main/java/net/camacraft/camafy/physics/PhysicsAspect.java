package net.camacraft.camafy.physics;

/**
 * The parts of an entity's physics another mod can take over. Full Stop (the physics mod) checks
 * these before acting, so a mod that scripts an entity's motion (MKW's karts, a grapple swing, a
 * meteor's blast) isn't also billed for crash damage, g-forces or smashed blocks.
 */
public enum PhysicsAspect {
    /** Stopping-force damage (walls, landings, falls), the passenger share, impact dismounts, impact sounds. */
    IMPACT,
    /** Felt acceleration and spin: status effects, HUD vignette/FOV, audio muffle. */
    G_FORCE,
    /** Slime/bed/honey reflection, water skipping, bounce camera and yaw corrections. */
    BOUNCE,
    /** Entity↔entity contact: momentum exchange, collision damage, auto-mount, velocity-scaled attack damage. */
    CONTACT,
    /** Breaking, cracking or triggering blocks (doors, buttons, bells), phasing and drag through blocks. */
    BLOCKS,
    /** Any other write to the entity's velocity, position or rotation (mount momentum, air control, drag fields). */
    MOTION,
    /** Altitude/depth pressure, water drag and slosh. */
    ENVIRONMENT;

    /** This aspect as a bit in a claim mask. */
    public final int bit = 1 << ordinal();

    /** Every aspect. */
    public static final int ALL = (1 << values().length) - 1;

    /** The mask with exactly these aspects. */
    public static int bits(PhysicsAspect... aspects) {
        int mask = 0;
        for (PhysicsAspect aspect : aspects) mask |= aspect.bit;
        return mask;
    }

    public boolean in(int mask) {
        return (mask & bit) != 0;
    }
}
