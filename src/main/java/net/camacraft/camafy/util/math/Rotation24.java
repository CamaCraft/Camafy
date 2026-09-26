package net.camacraft.camafy.util.math;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The 24 grid orientations of a block (Gravity Unbound's sticky blocks), moved here unchanged.
 *
 * <p>An orientation is {@code (Direction bottom, int spin)}:
 * <ul>
 *   <li>{@code bottom}: the WORLD direction the block's LOCAL down points (a chest on the
 *       ceiling has {@code bottom == UP});</li>
 *   <li>{@code spin} (0-3): quarter turns about the block's local vertical axis, applied in
 *       LOCAL space before the bottom rotation.</li>
 * </ul>
 *
 * <p>Quaternion convention: {@code Q(bottom, spin) = BASE(bottom) * R_localY(spin * 90deg)},
 * where {@code BASE} is the single-axis rotation taking local down onto {@code bottom}
 * (identity for DOWN, rotX(180) for UP, rotX(+-90) for NORTH/SOUTH, rotZ(+-90) for EAST/WEST).
 * {@code Q} rotates LOCAL space into WORLD space; a renderer applies the whole quaternion about
 * the block centre and nothing else, because the front-facing is baked into the spin.
 *
 * <p>Every rotation is an exact quarter turn, so mapped directions and rotated
 * {@link VoxelShape}s stay axis-aligned.
 *
 * <p>Gravity Unbound's placement pickers also read the placer's gravity and Valkyrien Skies'
 * placement transform; those lookups stay in Gravity Unbound, which hands the resulting grid
 * vectors to {@link #forPlacement} and {@link #forClickedFace}.
 */
public final class Rotation24 {
    /**
     * The local direction a front-facing block model looks toward in its identity pose.
     * Vanilla block-entity models (the chest, etc.) are authored facing SOUTH.
     */
    public static final Direction LOCAL_FRONT = Direction.SOUTH;

    public static final int COUNT = 24;

    /** Orientation quaternions, indexed by {@link #index(Direction, int)}. */
    private static final Quaternionf[] QUATERNIONS = new Quaternionf[COUNT];
    /** localToWorld table: [orientation index][local ordinal]. */
    private static final Direction[][] LOCAL_TO_WORLD = new Direction[COUNT][6];

    static {
        for (Direction bottom : Direction.values()) {
            Quaternionf base = baseRotation(bottom);
            for (int spin = 0; spin < 4; spin++) {
                // spin about the LOCAL Y axis first, then take local down onto the bottom face
                // (JOML's rotateY post-multiplies)
                Quaternionf q = new Quaternionf(base).rotateY(spin * Mth.HALF_PI);
                int idx = index(bottom, spin);
                QUATERNIONS[idx] = q;
                for (Direction local : Direction.values()) {
                    Vector3f v = q.transform(local.step());
                    LOCAL_TO_WORLD[idx][local.ordinal()] = Direction.getNearest(v.x(), v.y(), v.z());
                }
            }
        }
    }

    private Rotation24() {}

    /** The single-axis rotation taking local DOWN onto {@code bottom}. */
    private static Quaternionf baseRotation(Direction bottom) {
        return switch (bottom) {
            case DOWN -> new Quaternionf();
            case UP -> new Quaternionf().rotationX(Mth.PI);
            case NORTH -> new Quaternionf().rotationX(Mth.HALF_PI);
            case SOUTH -> new Quaternionf().rotationX(-Mth.HALF_PI);
            case EAST -> new Quaternionf().rotationZ(Mth.HALF_PI);
            case WEST -> new Quaternionf().rotationZ(-Mth.HALF_PI);
        };
    }

    /** Dense 0-23 index for an orientation, for lookup tables. */
    public static int index(Direction bottom, int spin) {
        return bottom.ordinal() * 4 + (spin & 3);
    }

    /** The rotation from LOCAL into WORLD space for this orientation (a copy, safe to mutate). */
    public static Quaternionf quaternion(Direction bottom, int spin) {
        return new Quaternionf(QUATERNIONS[index(bottom, spin)]);
    }

    /** Maps a block-local grid direction to its world direction. */
    public static Direction localToWorld(Direction local, Direction bottom, int spin) {
        return LOCAL_TO_WORLD[index(bottom, spin)][local.ordinal()];
    }

    /** Maps a world grid direction back to block-local space. */
    public static Direction worldToLocal(Direction world, Direction bottom, int spin) {
        Direction[] table = LOCAL_TO_WORLD[index(bottom, spin)];
        for (Direction local : Direction.values()) {
            if (table[local.ordinal()] == world) {
                return local;
            }
        }
        throw new IllegalStateException("unreachable: LOCAL_TO_WORLD is a bijection");
    }

    /** An orientation picked for a placement. */
    public record Orientation(Direction bottom, int spin) {}

    /**
     * The spin (0-3) whose front points most along {@code gridFrontVec} for this bottom face.
     * Compared as vectors rather than snapped directions, so it stays robust when the wanted
     * front is not axis-aligned in the grid (a placer on a rotated ship looks between its
     * grid's cardinals).
     */
    public static int spinForFront(Direction bottom, Vec3 gridFrontVec) {
        int best = 0;
        double bestDot = -Double.MAX_VALUE;
        for (int spin = 0; spin < 4; spin++) {
            Direction front = localToWorld(LOCAL_FRONT, bottom, spin);
            double dot = front.getStepX() * gridFrontVec.x
                    + front.getStepY() * gridFrontVec.y
                    + front.getStepZ() * gridFrontVec.z;
            if (dot > bestDot) {
                bestDot = dot;
                best = spin;
            }
        }
        return best;
    }

    /**
     * The orientation for a block placed by someone whose gravity points {@code gridDown} and who
     * looks along {@code gridLook}, both in the block grid of the placement: the bottom face is
     * the placer's down and the front turns TOWARD the placer. Gravity Unbound's
     * {@code fromPlacement(placer, level, pos)} with the grid vectors already worked out.
     *
     * <p>The full (pitched) look is fine: the spin candidates are perpendicular to the bottom
     * face, so the dot product projects the look into the face's plane by itself.
     */
    public static Orientation forPlacement(Vec3 gridDown, Vec3 gridLook) {
        Direction bottom = Direction.getNearest(gridDown.x, gridDown.y, gridDown.z);
        return new Orientation(bottom, spinForFront(bottom, gridLook.scale(-1)));
    }

    /**
     * The orientation for a block placed AGAINST a clicked face: it sits on that surface
     * whatever the placer's gravity (carpets, rails, redstone lie flat on what was clicked), and
     * its front turns along the placer's grid-space look. Spin 0 without a look. Gravity
     * Unbound's {@code fromClickedFace(placer, level, pos, face)} with the look worked out.
     */
    public static Orientation forClickedFace(Direction clickedFace, @Nullable Vec3 gridLook) {
        Direction bottom = clickedFace.getOpposite();
        return new Orientation(bottom, gridLook == null ? 0 : spinForFront(bottom, gridLook));
    }

    /**
     * An axis-aligned {@link VoxelShape} rotated by the orientation about the block centre.
     * Quarter turns keep every box axis-aligned, so the result is exact once float error is
     * snapped away.
     */
    public static VoxelShape rotateShape(VoxelShape shape, Direction bottom, int spin) {
        if (bottom == Direction.DOWN && (spin & 3) == 0) {
            return shape;
        }
        Quaternionf q = QUATERNIONS[index(bottom, spin)];
        VoxelShape result = Shapes.empty();
        for (AABB box : shape.toAabbs()) {
            // rotate two opposite corners about the centre; min/max restores the box, which is
            // valid because the rotation is a quarter turn
            Vector3f lo = q.transform(new Vector3f(
                    (float) (box.minX - 0.5), (float) (box.minY - 0.5), (float) (box.minZ - 0.5)));
            Vector3f hi = q.transform(new Vector3f(
                    (float) (box.maxX - 0.5), (float) (box.maxY - 0.5), (float) (box.maxZ - 0.5)));
            result = Shapes.or(result, Shapes.box(
                    snap(Math.min(lo.x(), hi.x()) + 0.5),
                    snap(Math.min(lo.y(), hi.y()) + 0.5),
                    snap(Math.min(lo.z(), hi.z()) + 0.5),
                    snap(Math.max(lo.x(), hi.x()) + 0.5),
                    snap(Math.max(lo.y(), hi.y()) + 0.5),
                    snap(Math.max(lo.z(), hi.z()) + 0.5)));
        }
        return result.optimize();
    }

    /** Snaps a coordinate to the nearest 1/16 when it is within float rounding of it. */
    private static double snap(double value) {
        double scaled = value * 16.0;
        double rounded = Math.round(scaled);
        return Math.abs(scaled - rounded) < 1.0E-3 ? rounded / 16.0 : value;
    }
}
