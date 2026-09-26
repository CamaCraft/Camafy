package net.camacraft.camafy.physics;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Velocity-against-surface maths for collisions: how hard something is moving INTO a surface,
 * and what is left after it bounces. Unit-agnostic (the mods use m/s; see
 * {@link net.camacraft.camafy.util.math.Units}). Normals are unit vectors pointing OUT of the
 * surface, towards the thing that hits it.
 *
 * <p>How hard a hit has to be to count, and how bouncy each block is, are each mod's own rules
 * and stay there.
 */
public final class Impacts {
    private Impacts() {}

    /**
     * The speed INTO a surface: positive when approaching it, negative when leaving. For two
     * bodies pass the relative velocity (mine minus theirs) and the contact normal pointing
     * from them towards me.
     */
    public static double approachSpeed(Vec3 velocity, Vec3 normal) {
        return -velocity.dot(normal);
    }

    /**
     * How fast {@code a} and {@code b} are closing along the line between them: positive when
     * the gap is shrinking. Zero when they are closer than {@link Vec3#normalize()}'s 1e-4 (the
     * line is undefined), which keeps Full Stop's {@code calculateApproachVelocity} result.
     */
    public static double closingSpeed(Vec3 positionA, Vec3 velocityA, Vec3 positionB, Vec3 velocityB) {
        Vec3 aToB = positionB.subtract(positionA);
        double distance = aToB.length();
        if (distance < 1.0E-4) return 0.0;
        return velocityA.subtract(velocityB).dot(aToB) / distance;
    }

    /** The part of {@code velocity} along the surface (the normal part removed). */
    public static Vec3 tangentialPart(Vec3 velocity, Vec3 normal) {
        return velocity.subtract(normal.scale(velocity.dot(normal)));
    }

    /**
     * The velocity after bouncing off a surface, or null when it is not moving into it.
     * {@code restitution} is the share of the speed into the surface given back out of it
     * (1 = perfectly elastic, 0 = stops dead against it) and {@code friction} the share of the
     * speed along the surface that survives (1 = frictionless).
     *
     * <p>Full Stop wrote the same result with a negated restitution
     * ({@code tangential * friction + normalPart * restitution}, slime at -1.0): pass
     * {@code -thatRestitution} here.
     */
    @Nullable
    public static Vec3 bounce(Vec3 velocity, Vec3 normal, double restitution, double friction) {
        double into = velocity.dot(normal);
        if (into >= 0) return null;
        Vec3 normalPart = normal.scale(into);
        Vec3 tangential = velocity.subtract(normalPart);
        return tangential.scale(friction).add(normalPart.scale(-restitution));
    }
}
