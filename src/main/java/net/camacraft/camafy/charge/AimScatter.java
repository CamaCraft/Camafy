package net.camacraft.camafy.charge;

import net.camacraft.camafy.util.math.EntityRotation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Random aim error for a release: a throw or a cast that leaves the hand a little off where it
 * was aimed. Better Toss scatters every throw by its focus and strain; Nice Catch scatters a cast
 * held too long by its {@link HoldStrain}.
 */
public final class AimScatter {
    /** The pitch a scattered direction is kept inside, so it never flips over the vertical. */
    public static final double MAX_PITCH = 89.9D;

    private AimScatter() {}

    /**
     * {@code direction} turned by up to {@code degrees} in yaw and, separately, in pitch, each a
     * triangular distribution centred on the aim ({@code random.triangle(0, degrees)}, yaw drawn
     * first), with the pitch kept within {@link #MAX_PITCH}. The result is a unit vector; with
     * {@code degrees <= 0} the direction comes back unchanged and nothing is drawn from
     * {@code random}. Better Toss's own spread, moved here unchanged apart from double precision.
     */
    public static Vec3 scatter(Vec3 direction, RandomSource random, double degrees) {
        if (!(degrees > 0.0D)) return direction;
        EntityRotation.YawPitch aim = EntityRotation.yawPitch(direction);
        double yaw = aim.yaw() + random.triangle(0.0D, degrees);
        double pitch = Mth.clamp(aim.pitch() + random.triangle(0.0D, degrees), -MAX_PITCH, MAX_PITCH);
        return EntityRotation.direction(yaw, pitch);
    }

    /** {@link #scatter} for a velocity: the direction scattered, the speed kept. A zero vector is returned as it is. */
    public static Vec3 scatterVelocity(Vec3 velocity, RandomSource random, double degrees) {
        double speed = velocity.length();
        if (!(degrees > 0.0D) || speed < 1.0E-8D) return velocity;
        return scatter(velocity, random, degrees).scale(speed);
    }
}
