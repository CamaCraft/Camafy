package net.camacraft.camafy.util.math;

import net.camacraft.camafy.util.anim.Approach;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/**
 * Minecraft's entity and camera angle conventions, written once. Yaw is degrees clockwise from
 * south (+Z) seen from above, so yaw 0 looks along +Z and yaw 90 along -X; pitch is degrees
 * with positive looking DOWN. Neither is the textbook {@code atan2} convention, which is why
 * {@code Math.toDegrees(Math.atan2(-dx, dz))} had been re-typed at some thirty call sites.
 *
 * <p>Everything here is in the world frame. For the same questions asked inside a rotated
 * frame (a gravity field, a ship deck), use the frame's own helpers,
 * {@code GravityFrame.lookToWorld} and friends, which apply these conventions in its axes.
 *
 * <p>Parameter order is always (yaw, pitch[, roll]). Vanilla's {@code calculateViewVector}
 * takes (pitch, yaw), and vanilla's {@code Vec2} rotation is (pitch, yaw); neither is copied.
 */
public final class EntityRotation {
    private EntityRotation() {}

    /** A yaw and pitch in degrees. */
    public record YawPitch(float yaw, float pitch) {}

    /** A yaw, pitch and roll in degrees; roll as Forge's camera-angles event applies it. */
    public record YawPitchRoll(float yaw, float pitch, float roll) {}

    // ---- angles -> vectors ----

    /**
     * Bit-for-bit what {@code Entity.getViewVector} returns for these angles: vanilla's float
     * arithmetic and {@link Mth#sin} tables. Use it when a result must match what vanilla (or
     * another mod) computed from the same rotation, e.g. a pick ray.
     */
    public static Vec3 viewVector(float yaw, float pitch) {
        float f = pitch * ((float) Math.PI / 180F);
        float f1 = -yaw * ((float) Math.PI / 180F);
        float f2 = Mth.cos(f1);
        float f3 = Mth.sin(f1);
        float f4 = Mth.cos(f);
        float f5 = Mth.sin(f);
        return new Vec3(f3 * f4, -f5, f2 * f4);
    }

    /**
     * The unit look direction in double precision. Vanilla's lookup tables are only good to
     * about 1e-4, which shows up as drift when angles go through a vector and back (frame
     * conversions); this round-trips with {@link #yawPitch(Vec3)} to float precision.
     */
    public static Vec3 direction(double yaw, double pitch) {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        double cosPitch = Math.cos(p);
        return new Vec3(-Math.sin(y) * cosPitch, -Math.sin(p), Math.cos(y) * cosPitch);
    }

    /** The horizontal unit direction a yaw faces: {@code (-sin, 0, cos)}. */
    public static Vec3 facing(double yaw) {
        double y = Math.toRadians(yaw);
        return new Vec3(-Math.sin(y), 0.0, Math.cos(y));
    }

    /**
     * The viewer's right hand for a yaw, level whatever the pitch: {@code (-cos, 0, -sin)}.
     * (Facing south, west is on your right.)
     */
    public static Vec3 right(double yaw) {
        double y = Math.toRadians(yaw);
        return new Vec3(-Math.cos(y), 0.0, -Math.sin(y));
    }

    /** The top of the view for a yaw and pitch with no roll: {@link #direction} tipped back 90 degrees. */
    public static Vec3 up(double yaw, double pitch) {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        double sinPitch = Math.sin(p);
        return new Vec3(-sinPitch * Math.sin(y), Math.cos(p), sinPitch * Math.cos(y));
    }

    // ---- vectors -> angles ----

    /**
     * The yaw of a horizontal heading, in (-180, 180]. Meaningless for a vertical vector (it
     * returns 0 or 180); callers that can meet one check the pitch first.
     */
    public static float yaw(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    public static float yaw(Vec3 direction) {
        return yaw(direction.x, direction.z);
    }

    /** The pitch of a direction (any length), in [-90, 90], positive looking down. */
    public static float pitch(Vec3 direction) {
        double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
        return (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
    }

    /** Yaw and pitch of a direction (any length); the inverse of {@link #direction}. */
    public static YawPitch yawPitch(Vec3 direction) {
        return new YawPitch(yaw(direction), pitch(direction));
    }

    /**
     * The roll (degrees) that turns the top of a yaw/pitch view onto {@code desiredUp}. Undefined
     * when {@code desiredUp} lies along the view direction.
     */
    public static float roll(double yaw, double pitch, Vec3 desiredUp) {
        return (float) Math.toDegrees(Math.atan2(desiredUp.dot(right(yaw)), desiredUp.dot(up(yaw, pitch))));
    }

    // ---- quaternions ----

    /**
     * The orientation of a view with this yaw, pitch and roll, as a LOCAL-to-WORLD rotation with
     * local +Z forward, +Y up and +X to the left: vanilla's {@code Camera} rotation, plus roll the
     * way Forge's camera-angles event applies it. {@code orientation(y, p, 0)} maps +Z onto
     * {@link #direction(double, double)}.
     */
    public static Quaterniond orientation(double yaw, double pitch, double roll) {
        return new Quaterniond().rotationYXZ(-Math.toRadians(yaw), Math.toRadians(pitch), Math.toRadians(roll));
    }

    /**
     * The inverse of {@link #orientation}. Looking straight up or down, yaw and roll turn about
     * the same axis; the whole turn is then reported as yaw with zero roll, which reproduces
     * the orientation exactly instead of picking an arbitrary split that would spin a camera.
     */
    public static YawPitchRoll yawPitchRoll(Quaterniondc orientation) {
        Vector3d forward = orientation.transform(new Vector3d(0, 0, 1));
        double horizontal = Math.sqrt(forward.x * forward.x + forward.z * forward.z);
        float pitch = (float) -Math.toDegrees(Math.atan2(forward.y, horizontal));
        if (horizontal < 1.0E-7) {
            // local +X (left) is level and at yaw's (cos, 0, sin) when roll is zero
            Vector3d left = orientation.transform(new Vector3d(1, 0, 0));
            return new YawPitchRoll((float) Math.toDegrees(Math.atan2(left.z, left.x)), pitch, 0.0F);
        }
        float yaw = yaw(forward.x, forward.z);
        Vector3d up = orientation.transform(new Vector3d(0, 1, 0));
        return new YawPitchRoll(yaw, pitch, roll(yaw, pitch, new Vec3(up.x, up.y, up.z)));
    }

    /**
     * An upright LOCAL-to-WORLD rotation standing on {@code up}: local +Y is {@code up} exactly,
     * local +Z is {@code forwardHint} with its {@code up} part removed, local +X is
     * {@code up x forward}. The hint need not be perpendicular or normalised.
     *
     * <p>Never returns NaN: when the hint is (nearly) parallel to {@code up} it falls back to
     * world up, then world south, one of which always works. An orientation NaN spreads into
     * positions and cannot be recovered, so this path must not fail. A zero {@code up} is
     * taken as world up.
     */
    public static Quaterniond frameRotation(Vec3 up, Vec3 forwardHint) {
        Vector3d u = new Vector3d(up.x, up.y, up.z);
        if (!(u.lengthSquared() > 1.0E-12)) {
            u.set(0, 1, 0);
        }
        u.normalize();
        Vector3d f = perpendicular(new Vector3d(forwardHint.x, forwardHint.y, forwardHint.z), u);
        if (f == null) {
            f = perpendicular(Math.abs(u.y) < 0.9 ? new Vector3d(0, 1, 0) : new Vector3d(0, 0, 1), u);
        }
        Vector3d left = new Vector3d(u).cross(f).normalize();
        return new Quaterniond().setFromNormalized(new Matrix3d(left, u, f));
    }

    /** {@code v} with its component along unit {@code axis} removed and normalised, or null if nothing is left. */
    private static Vector3d perpendicular(Vector3d v, Vector3d axis) {
        v.fma(-v.dot(axis), axis);
        double lengthSquared = v.lengthSquared();
        return lengthSquared > 1.0E-12 ? v.div(Math.sqrt(lengthSquared)) : null;
    }

    // ---- wrapping ----

    /** An angle in degrees wrapped into [-180, 180). The float version is {@link Approach#wrapDegrees}. */
    public static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    /**
     * The signed shortest turn from {@code from} to {@code to}, in [-180, 180). Without it a turn
     * across the 0/360 seam goes the long way round and a camera whips a full circle.
     */
    public static float angleDelta(float from, float to) {
        return Approach.wrapDegrees(to - from);
    }

    public static double angleDelta(double from, double to) {
        return wrapDegrees(to - from);
    }
}
