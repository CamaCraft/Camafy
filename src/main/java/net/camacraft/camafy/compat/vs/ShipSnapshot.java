package net.camacraft.camafy.compat.vs;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4dc;

/**
 * A ship's pose, bounds and motion frozen at one moment, safe to read from any thread (light
 * propagators, chunk builders) while the game thread moves on. Truly immutable: the transform
 * arrays are copied in and copied out, and nothing references VS.
 *
 * <p>Transforms are the top three rows of the affine matrix,
 * {@code {m00,m10,m20,m30, m01,m11,m21,m31, m02,m12,m22,m32}} in JOML's column-row naming, so
 * applying one is three dot products.
 *
 * @param id              the ship's id
 * @param clientShip      whether it was taken from a client-side ship
 * @param shipToWorld     ship-to-world rows (12 values; the accessor returns a copy)
 * @param worldToShip     world-to-ship rows (12 values; the accessor returns a copy)
 * @param worldBounds     the ship's bounds in world space
 * @param shipyardBounds  the ship's blocks in ship space, as block edges (max = last block + 1),
 *                        or null when it had no blocks
 * @param position        centre of mass, world space
 * @param velocity        m/s, world axes
 * @param angularVelocity rad/s, world axes
 * @param scale           uniform ship-to-world scale
 */
public record ShipSnapshot(long id, boolean clientShip, double[] shipToWorld, double[] worldToShip,
                           AABB worldBounds, @Nullable AABB shipyardBounds, Vec3 position, Vec3 velocity,
                           Vec3 angularVelocity, double scale) {

    public ShipSnapshot {
        if (shipToWorld.length != 12 || worldToShip.length != 12) {
            throw new IllegalArgumentException("transform rows must have 12 values");
        }
        shipToWorld = shipToWorld.clone();
        worldToShip = worldToShip.clone();
    }

    /** The top three rows of an affine matrix, in this record's layout. */
    public static double[] rows(Matrix4dc m) {
        return new double[]{
                m.m00(), m.m10(), m.m20(), m.m30(),
                m.m01(), m.m11(), m.m21(), m.m31(),
                m.m02(), m.m12(), m.m22(), m.m32()};
    }

    @Override
    public double[] shipToWorld() {
        return shipToWorld.clone();
    }

    @Override
    public double[] worldToShip() {
        return worldToShip.clone();
    }

    public Vec3 toWorld(Vec3 shipPos) {
        return apply(shipToWorld, shipPos.x, shipPos.y, shipPos.z);
    }

    public Vec3 toShip(Vec3 worldPos) {
        return apply(worldToShip, worldPos.x, worldPos.y, worldPos.z);
    }

    /** Allocation-free: writes the world position of a ship-space point into {@code out[0..2]}. */
    public void toWorld(double x, double y, double z, double[] out) {
        apply(shipToWorld, x, y, z, out);
    }

    /** Allocation-free: writes the ship-space position of a world point into {@code out[0..2]}. */
    public void toShip(double x, double y, double z, double[] out) {
        apply(worldToShip, x, y, z, out);
    }

    /** Whether a ship-space point lies within the ship's blocks, grown by {@code margin}. */
    public boolean shipyardContains(double x, double y, double z, double margin) {
        AABB b = shipyardBounds;
        return b != null && x >= b.minX - margin && x <= b.maxX + margin && y >= b.minY - margin
                && y <= b.maxY + margin && z >= b.minZ - margin && z <= b.maxZ + margin;
    }

    /** Whether a world point lies within the ship's world bounds, grown by {@code inflate}. */
    public boolean worldContains(double x, double y, double z, double inflate) {
        AABB b = worldBounds;
        return x >= b.minX - inflate && x <= b.maxX + inflate && y >= b.minY - inflate
                && y <= b.maxY + inflate && z >= b.minZ - inflate && z <= b.maxZ + inflate;
    }

    /** Velocity of the ship's material at a world point, m/s (v + ω × r), as of the snapshot. */
    public Vec3 velocityAt(double x, double y, double z) {
        double rx = x - position.x, ry = y - position.y, rz = z - position.z;
        Vec3 w = angularVelocity;
        return new Vec3(velocity.x + (w.y * rz - w.z * ry), velocity.y + (w.z * rx - w.x * rz),
                velocity.z + (w.x * ry - w.y * rx));
    }

    private static Vec3 apply(double[] r, double x, double y, double z) {
        return new Vec3(r[0] * x + r[1] * y + r[2] * z + r[3],
                r[4] * x + r[5] * y + r[6] * z + r[7],
                r[8] * x + r[9] * y + r[10] * z + r[11]);
    }

    private static void apply(double[] r, double x, double y, double z, double[] out) {
        out[0] = r[0] * x + r[1] * y + r[2] * z + r[3];
        out[1] = r[4] * x + r[5] * y + r[6] * z + r[7];
        out[2] = r[8] * x + r[9] * y + r[10] * z + r[11];
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ShipSnapshot s && s.id == id && s.clientShip == clientShip
                && java.util.Arrays.equals(s.shipToWorld, shipToWorld) && s.worldBounds.equals(worldBounds));
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id) * 31 + java.util.Arrays.hashCode(shipToWorld);
    }

    @Override
    public String toString() {
        return "ShipSnapshot[" + id + (clientShip ? ", client" : ", server") + ", at " + position + "]";
    }
}
