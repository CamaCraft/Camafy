package net.camacraft.camafy.util.anim;

/**
 * Three different things the mods each called "approach", under names that say which:
 * a fixed step, a frame-rate-independent exponential blend, and an angle lerp.
 */
public final class Approach {
    private Approach() {}

    /** Moves {@code current} toward {@code target} by at most {@code maxStep}, never past it. */
    public static float moveTowards(float current, float target, float maxStep) {
        if (current < target) return Math.min(current + maxStep, target);
        return Math.max(current - maxStep, target);
    }

    public static double moveTowards(double current, double target, double maxStep) {
        if (current < target) return Math.min(current + maxStep, target);
        return Math.max(current - maxStep, target);
    }

    /**
     * The blend factor that closes {@code 1 - e^(-rate * dt)} of the gap in {@code dtSeconds},
     * so smoothing looks the same at any frame rate. Use as {@code lerp(expFactor(..), cur, target)}.
     */
    public static float expFactor(float ratePerSecond, float dtSeconds) {
        if (ratePerSecond <= 0.0F || dtSeconds <= 0.0F) return 0.0F;
        return 1.0F - (float) Math.exp(-ratePerSecond * dtSeconds);
    }

    /** Linear interpolation between two angles in degrees along the shorter way round. */
    public static float lerpAngleDeg(float from, float to, float t) {
        return from + wrapDegrees(to - from) * t;
    }

    /** An angle in degrees wrapped into [-180, 180). */
    public static float wrapDegrees(float degrees) {
        float d = degrees % 360.0F;
        if (d >= 180.0F) d -= 360.0F;
        if (d < -180.0F) d += 360.0F;
        return d;
    }
}
