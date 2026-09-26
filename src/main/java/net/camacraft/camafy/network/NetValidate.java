package net.camacraft.camafy.network;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Sanitises numbers a client sent. {@code Mth.clamp(NaN, lo, hi)} returns NaN, so clamping
 * alone lets a modified client poison server maths; everything here rejects NaN and infinity.
 */
public final class NetValidate {
    private NetValidate() {}

    /** {@code value} clamped to [min, max], or {@code fallback} if it isn't finite. */
    public static float finiteClamp(float value, float min, float max, float fallback) {
        if (!Float.isFinite(value)) return fallback;
        return value < min ? min : Math.min(value, max);
    }

    /** {@code value} clamped to [min, max], or 0 if it isn't finite. */
    public static float finiteClamp(float value, float min, float max) {
        return finiteClamp(value, min, max, 0.0F);
    }

    public static double finiteClamp(double value, double min, double max, double fallback) {
        if (!Double.isFinite(value)) return fallback;
        return value < min ? min : Math.min(value, max);
    }

    public static float finiteOr(float value, float fallback) {
        return Float.isFinite(value) ? value : fallback;
    }

    public static double finiteOr(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }

    /**
     * A client-reported angle: kept if finite and within {@code maxDelta} degrees of the
     * server's own value, otherwise the server's value.
     */
    public static float angle(float reported, float serverValue, float maxDelta) {
        if (!Float.isFinite(reported)) return serverValue;
        float delta = ((reported - serverValue) % 360.0F + 540.0F) % 360.0F - 180.0F;
        return Math.abs(delta) <= maxDelta ? reported : serverValue;
    }

    public static boolean isFinite(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    /** {@code v} if finite and no longer than {@code maxLength}; otherwise {@code fallback}. */
    public static Vec3 finiteVec(Vec3 v, double maxLength, Vec3 fallback) {
        if (!isFinite(v)) return fallback;
        return v.lengthSqr() <= maxLength * maxLength ? v : fallback;
    }

    /** A rotation a client sent: normalised if it is close to unit length, otherwise {@code null}. */
    public static Quaternionf unitQuat(Quaternionf q) {
        if (q == null || !Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w)) return null;
        float lengthSq = q.lengthSquared();
        if (Math.abs(lengthSq - 1.0F) > 0.05F) return null;
        return new Quaternionf(q).normalize();
    }
}
