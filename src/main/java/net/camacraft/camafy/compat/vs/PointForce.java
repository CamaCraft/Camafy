package net.camacraft.camafy.compat.vs;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One force for {@link ShipForces#setContinuous}: newtons along world axes, applied at a world
 * point or, when {@code worldPoint} is null, at the centre of mass (no torque). The point is
 * taken into ship space when the force is set, so it stays on the same spot of the hull as
 * the ship moves.
 */
public record PointForce(Vec3 force, @Nullable Vec3 worldPoint) {

    public PointForce {
        java.util.Objects.requireNonNull(force, "force");
    }

    /** A force at the centre of mass. */
    public static PointForce atCenter(Vec3 force) {
        return new PointForce(force, null);
    }

    public static PointForce at(Vec3 force, Vec3 worldPoint) {
        return new PointForce(force, worldPoint);
    }
}
