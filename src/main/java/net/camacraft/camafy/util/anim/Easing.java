package net.camacraft.camafy.util.anim;

/** Easing functions that take parameters, plus the small shaping curves several mods share. */
public final class Easing {
    private Easing() {}

    /** Hermite smoothstep over a clamped {@code t}. */
    public static double smoothstep(double t) {
        t = t < 0.0 ? 0.0 : Math.min(t, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    public static float smoothstep(float t) {
        return (float) smoothstep((double) t);
    }

    /** Where {@code x} sits between {@code edge0} and {@code edge1}, smoothstepped. */
    public static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 == edge0) return x < edge0 ? 0.0 : 1.0;
        return smoothstep((x - edge0) / (edge1 - edge0));
    }

    /**
     * A triangle wave: 0 → 1 over one unit of {@code t}, back to 0 over the next, repeating.
     * The charge-meter sweep Better Toss and Nice Catch both use.
     */
    public static float pingPong(float t) {
        float m = t % 2.0F;
        if (m < 0.0F) m += 2.0F;
        return m <= 1.0F ? m : 2.0F - m;
    }

    public static float outCubic(float t) {
        float u = 1.0F - clamp01(t);
        return 1.0F - u * u * u;
    }

    public static float inCubic(float t) {
        t = clamp01(t);
        return t * t * t;
    }

    public static float inOutCubic(float t) {
        t = clamp01(t);
        return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3) / 2.0F;
    }

    /** Overshoots past 1 before settling; {@code overshoot} 1.70158 is the classic amount. */
    public static float outBack(float t, float overshoot) {
        t = clamp01(t);
        float c3 = overshoot + 1.0F;
        float u = t - 1.0F;
        return 1.0F + c3 * u * u * u + overshoot * u * u;
    }

    public static float inBack(float t, float overshoot) {
        t = clamp01(t);
        float c3 = overshoot + 1.0F;
        return c3 * t * t * t - overshoot * t * t;
    }

    public static float inOutBack(float t, float overshoot) {
        t = clamp01(t);
        float c2 = overshoot * 1.525F;
        return t < 0.5F
                ? (float) (Math.pow(2.0 * t, 2) * ((c2 + 1.0F) * 2.0F * t - c2)) / 2.0F
                : (float) (Math.pow(2.0 * t - 2.0, 2) * ((c2 + 1.0F) * (t * 2.0F - 2.0F) + c2) + 2.0) / 2.0F;
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(v, 1.0F);
    }
}
