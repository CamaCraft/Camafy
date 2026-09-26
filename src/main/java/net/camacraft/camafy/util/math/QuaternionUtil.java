package net.camacraft.camafy.util.math;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Quaternion helpers from Gravity Unbound, moved here unchanged (same float precision, same
 * thresholds) so Gravity Unbound can switch its imports without any behaviour moving.
 *
 * <p>The reason to share them rather than use JOML's {@code rotationTo}: the 180 degree case.
 * Opposite vectors have no shortest arc, every half turn about every perpendicular axis is
 * equally short, and a frame that flips about an arbitrary axis spins the camera and the model
 * the wrong way. {@link #getRotationBetween(Vec3, Vec3, Vec3)} lets the caller name the axis
 * (usually the entity's current roll axis) so those flips are deterministic.
 */
public final class QuaternionUtil {
    private QuaternionUtil() {}

    /** The rotation for a view at this pitch and yaw (degrees), as Gravity Unbound's renderer builds it. */
    public static Quaternionf getViewRotation(float pitch, float yaw) {
        Quaternionf r1 = new Quaternionf().fromAxisAngleDeg(new Vector3f(1, 0, 0), pitch);
        Quaternionf r2 = new Quaternionf().fromAxisAngleDeg(new Vector3f(0, 1, 0), yaw + 180);
        r1.mul(r2);
        return r1;
    }

    /**
     * Shortest-arc rotation from {@code from} to {@code to}. When the vectors are (nearly)
     * antiparallel an arbitrary perpendicular axis is chosen; prefer
     * {@link #getRotationBetween(Vec3, Vec3, Vec3)} when a stable axis is available.
     */
    public static Quaternionf getRotationBetween(Vec3 from, Vec3 to) {
        return getRotationBetween(from, to, null);
    }

    /**
     * Shortest-arc rotation from {@code from} to {@code to}, turning about
     * {@code antiparallelAxis} when the two are opposite. The axis need not be perpendicular to
     * {@code from} (its parallel part is removed) and may be null.
     */
    public static Quaternionf getRotationBetween(Vec3 from, Vec3 to, Vec3 antiparallelAxis) {
        from = from.normalize();
        to = to.normalize();

        double dot = from.dot(to);

        if (dot >= 0.999999) {
            return new Quaternionf();
        }

        if (dot <= -0.999999) {
            // 180 degrees: the axis is ambiguous, so use the caller's when it is usable
            Vec3 axis = antiparallelAxis;
            if (axis == null || axis.lengthSqr() < 0.000001) {
                axis = from.cross(new Vec3(1, 0, 0));
                if (axis.lengthSqr() < 0.000001) {
                    axis = from.cross(new Vec3(0, 1, 0));
                }
            } else {
                // keep only the part perpendicular to `from`
                axis = axis.subtract(from.scale(axis.dot(from)));
                if (axis.lengthSqr() < 0.000001) {
                    axis = from.cross(new Vec3(1, 0, 0));
                    if (axis.lengthSqr() < 0.000001) {
                        axis = from.cross(new Vec3(0, 1, 0));
                    }
                }
            }
            axis = axis.normalize();
            return new Quaternionf().fromAxisAngleRad(
                    new Vector3f((float) axis.x, (float) axis.y, (float) axis.z),
                    (float) Math.PI);
        }

        Vec3 axis = from.cross(to).normalize();
        double angle = Math.acos(Mth.clamp(dot, -1.0, 1.0));
        return new Quaternionf().fromAxisAngleRad(
                new Vector3f((float) axis.x, (float) axis.y, (float) axis.z),
                (float) angle);
    }

    /** Angle in radians between two direction vectors (any length). */
    public static double angleBetween(Vec3 a, Vec3 b) {
        double dot = a.normalize().dot(b.normalize());
        return Math.acos(Mth.clamp(dot, -1.0, 1.0));
    }

    /**
     * Turns direction {@code from} towards {@code to} by at most {@code maxRadians}, returning a
     * unit vector. {@code antiparallelAxis} settles which way round a 180 degree target is.
     */
    public static Vec3 rotateTowards(Vec3 from, Vec3 to, double maxRadians, Vec3 antiparallelAxis) {
        double angle = angleBetween(from, to);
        if (angle <= maxRadians) {
            return to.normalize();
        }
        Quaternionf full = getRotationBetween(from, to, antiparallelAxis);
        Quaternionf partial = new Quaternionf().slerp(full, (float) (maxRadians / angle));
        return rotate(from.normalize(), partial);
    }

    /**
     * {@code vec} rotated by {@code quaternionf}, as a new vector (in float precision). Returning a
     * fresh {@link Vec3} rather than mutating a JOML vector avoids the forgotten-copy bugs.
     */
    public static Vec3 rotate(Vec3 vec, Quaternionf quaternionf) {
        Vector3f vector3f = vec.toVector3f();
        vector3f.rotate(quaternionf);
        return new Vec3(vector3f);
    }
}
