package net.camacraft.camafy.compat.gravity;

import net.camacraft.camafy.util.math.EntityRotation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;

/**
 * A rotated frame an entity lives in: which way is up for it, and how to move vectors in and
 * out. Usually an entity's gravity frame ({@link Gravity#frame}), but any world-to-local
 * rotation will do, a ship deck's included.
 *
 * <p>Vanilla entities live in the world frame, {@link #DEFAULT}, and every method has a
 * bit-exact fast path for it: without a gravity mod, code written against this class computes
 * exactly what it computed before. Under a field the frame is rotated, arbitrarily and not just
 * to a cardinal, so anything that splits VERTICAL from HORIZONTAL (a fall versus a wall hit,
 * a floor face versus a wall face) must ask the frame instead of reading {@code y}.
 *
 * <p>Double precision throughout (the rotation comes in as floats and is widened once), and a
 * frame that is an exact quarter-turn rotation, as Gravity Unbound's settled cardinal frames
 * are, transforms by an exact axis permutation: the same numbers Gravity Unbound's own switch
 * tables give, with no rounding. Immutable; read it once per entity per tick and keep it.
 */
public final class GravityFrame {
    public static final Vec3 WORLD_UP = new Vec3(0, 1, 0);

    /** The vanilla frame: up is +Y and every transform is the identity. */
    public static final GravityFrame DEFAULT = new GravityFrame(WORLD_UP, null, null, null);

    /** A matrix entry this close to 0 or 1 is taken as exactly that when detecting quarter turns. */
    private static final double AXIS_EPSILON = 1.0E-6;

    private final Vec3 up;
    /** World-to-local rotation; null for the identity. */
    @Nullable
    private final Quaterniond worldToLocal;
    /**
     * For quarter-turn frames: local component i is {@code sign[i] * world[source[i]]}.
     * Null for other rotations.
     */
    @Nullable
    private final int[] source;
    @Nullable
    private final int[] sign;

    private GravityFrame(Vec3 up, @Nullable Quaterniond worldToLocal, @Nullable int[] source, @Nullable int[] sign) {
        this.up = up;
        this.worldToLocal = worldToLocal;
        this.source = source;
        this.sign = sign;
    }

    /**
     * The frame of a WORLD-to-LOCAL rotation: the one Gravity Unbound's
     * {@code RotationUtil.vecWorldToPlayer} applies, i.e. the rotation that maps the entity's
     * down onto local {@code (0, -1, 0)}. The quaternion is copied; the caller's may be a shared
     * instance. The identity gives {@link #DEFAULT}; a zero or non-finite quaternion also gives
     * {@link #DEFAULT} rather than a NaN frame.
     */
    public static GravityFrame of(Quaternionfc worldToLocal) {
        return of(new Quaterniond(worldToLocal.x(), worldToLocal.y(), worldToLocal.z(), worldToLocal.w()));
    }

    /** As {@link #of(Quaternionfc)}, for a double-precision rotation. */
    public static GravityFrame of(Quaterniondc worldToLocal) {
        Quaterniond rotation = new Quaterniond(worldToLocal);
        double lengthSquared = rotation.lengthSquared();
        if (!(lengthSquared > 1.0E-12) || !Double.isFinite(lengthSquared)) {
            return DEFAULT;
        }
        // Left as given when already unit, so a float quaternion handed back out by
        // rotationF() is the provider's own bit for bit.
        if (Math.abs(lengthSquared - 1.0) > 1.0E-6) {
            rotation.normalize();
        }

        // The images of the world axes; column j of the world-to-local matrix.
        Vector3d[] columns = {
                rotation.transform(new Vector3d(1, 0, 0)),
                rotation.transform(new Vector3d(0, 1, 0)),
                rotation.transform(new Vector3d(0, 0, 1)),
        };
        int[] source = new int[3];
        int[] sign = new int[3];
        if (axisPermutation(columns, source, sign)) {
            if (source[0] == 0 && source[1] == 1 && source[2] == 2 && sign[0] > 0 && sign[1] > 0 && sign[2] > 0) {
                return DEFAULT;
            }
            return new GravityFrame(permutedToWorld(source, sign, 0, 1, 0), rotation, source, sign);
        }
        Vector3d up = rotation.transformInverse(new Vector3d(0, 1, 0));
        return new GravityFrame(new Vec3(up.x, up.y, up.z), rotation, null, null);
    }

    /**
     * Whether the matrix with these columns is a signed permutation (a quarter-turn rotation),
     * filling {@code source}/{@code sign} for each local axis when it is.
     */
    private static boolean axisPermutation(Vector3d[] columns, int[] source, int[] sign) {
        boolean[] used = new boolean[3];
        for (int row = 0; row < 3; row++) {
            int found = -1;
            for (int col = 0; col < 3; col++) {
                double m = columns[col].get(row);
                double magnitude = Math.abs(m);
                if (magnitude > 1.0 - AXIS_EPSILON) {
                    if (found >= 0) return false;
                    found = col;
                    sign[row] = m > 0 ? 1 : -1;
                } else if (magnitude > AXIS_EPSILON) {
                    return false;
                }
            }
            if (found < 0 || used[found]) return false;
            used[found] = true;
            source[row] = found;
        }
        return true;
    }

    public boolean isDefault() {
        return worldToLocal == null;
    }

    /** World-space unit vector pointing away from gravity. */
    public Vec3 up() {
        return up;
    }

    /** The cardinal closest to {@link #up()}: the block face "above" the entity. */
    public Direction nearestUp() {
        return worldToLocal == null ? Direction.UP : Direction.getNearest(up.x, up.y, up.z);
    }

    /** The world-to-local rotation as a new quaternion (identity for the default frame). */
    public Quaterniond rotation() {
        return worldToLocal == null ? new Quaterniond() : new Quaterniond(worldToLocal);
    }

    /** {@link #rotation()} in float, for pose stacks and JOML float maths. */
    public Quaternionf rotationF() {
        Quaterniond q = worldToLocal;
        return q == null ? new Quaternionf() : new Quaternionf((float) q.x, (float) q.y, (float) q.z, (float) q.w);
    }

    // ---- vectors ----

    /** A world vector in the entity's local frame (local +Y = up). The same instance in the default frame. */
    public Vec3 worldToLocal(Vec3 v) {
        if (worldToLocal == null) return v;
        if (source != null) {
            return new Vec3(pick(v, 0), pick(v, 1), pick(v, 2));
        }
        Vector3d d = worldToLocal.transform(new Vector3d(v.x, v.y, v.z));
        return new Vec3(d.x, d.y, d.z);
    }

    /** A local-frame vector in world axes. The same instance in the default frame. */
    public Vec3 localToWorld(Vec3 v) {
        if (worldToLocal == null) return v;
        return localToWorld(v.x, v.y, v.z);
    }

    /** {@link #localToWorld(Vec3)} for loose components, e.g. an offset from the feet. */
    public Vec3 localToWorld(double x, double y, double z) {
        if (worldToLocal == null) return new Vec3(x, y, z);
        if (source != null) return permutedToWorld(source, sign, x, y, z);
        Vector3d d = worldToLocal.transformInverse(new Vector3d(x, y, z));
        return new Vec3(d.x, d.y, d.z);
    }

    /** Local to world for a quarter-turn frame: the inverse of a signed permutation is its transpose. */
    private static Vec3 permutedToWorld(int[] source, int[] sign, double x, double y, double z) {
        double[] world = new double[3];
        world[source[0]] = sign[0] * x;
        world[source[1]] = sign[1] * y;
        world[source[2]] = sign[2] * z;
        return new Vec3(world[0], world[1], world[2]);
    }

    private double pick(Vec3 v, int localAxis) {
        double component = switch (source[localAxis]) {
            case 0 -> v.x;
            case 1 -> v.y;
            default -> v.z;
        };
        return sign[localAxis] * component;
    }

    // ---- vertical / horizontal ----

    /** Signed component along up (positive = rising). Exactly {@code v.y} in the default frame. */
    public double vertical(Vec3 v) {
        return worldToLocal == null ? v.y : v.dot(up);
    }

    /** The part perpendicular to up. Exactly {@code (x, 0, z)} in the default frame. */
    public Vec3 horizontalPart(Vec3 v) {
        if (worldToLocal == null) return new Vec3(v.x, 0, v.z);
        return v.subtract(up.scale(v.dot(up)));
    }

    /** Length of the part perpendicular to up. Exactly {@link Vec3#horizontalDistance()} in the default frame. */
    public double horizontalDistance(Vec3 v) {
        return worldToLocal == null ? v.horizontalDistance() : horizontalPart(v).length();
    }

    // ---- block faces ----

    /**
     * How much a block face points along up: +1 for a floor the entity stands on, -1 for a
     * ceiling, 0 for a wall. World faces are cardinal, so under a tilted frame a face can be
     * "mostly" any of the three.
     */
    public double faceUpness(Direction face) {
        if (worldToLocal == null) return face.getStepY();
        return face.getStepX() * up.x + face.getStepY() * up.y + face.getStepZ() * up.z;
    }

    /** A face the entity would land ON (vanilla: UP). */
    public boolean isFloorFace(Direction face) {
        return faceUpness(face) > 0.5;
    }

    /** A face the entity would run INTO (vanilla: the four horizontal faces). */
    public boolean isWallFace(Direction face) {
        return Math.abs(faceUpness(face)) <= 0.5;
    }

    /**
     * The highest point of a block cell measured along up, comparable with
     * {@link #vertical(Vec3) vertical(position)}: {@code y + 1} in the default frame, otherwise
     * the corner of the cell that reaches furthest along up.
     */
    public double blockTop(BlockPos pos) {
        if (worldToLocal == null) return pos.getY() + 1.0;
        double top = -Double.MAX_VALUE;
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = 0; dz <= 1; dz++) {
                    double along = (pos.getX() + dx) * up.x + (pos.getY() + dy) * up.y + (pos.getZ() + dz) * up.z;
                    if (along > top) top = along;
                }
            }
        }
        return top;
    }

    // ---- looking around inside the frame ----

    /**
     * The world direction of a look whose yaw and pitch are measured in this frame, which is
     * how Gravity Unbound stores a rotated entity's rotation. Double precision; in the default
     * frame it is {@link EntityRotation#direction} (not the table-based vanilla view vector).
     */
    public Vec3 lookToWorld(float yaw, float pitch) {
        return localToWorld(EntityRotation.direction(yaw, pitch));
    }

    /** The world direction of a frame-local yaw's level heading (along the frame's tangent plane). */
    public Vec3 facingToWorld(float yaw) {
        return localToWorld(EntityRotation.facing(yaw));
    }

    /** The frame-local yaw and pitch that look along a world direction. */
    public EntityRotation.YawPitch localYawPitch(Vec3 worldDirection) {
        return EntityRotation.yawPitch(worldToLocal(worldDirection));
    }

    @Override
    public String toString() {
        return worldToLocal == null ? "GravityFrame[default]" : "GravityFrame[up=" + up + (source != null ? ", exact" : "") + "]";
    }
}
