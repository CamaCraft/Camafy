package net.camacraft.camafy.mob.herd;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.util.GoalUtils;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.ai.util.RandomPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Spots for a running herd member (0.1.114), found as vanilla's {@link LandRandomPos} finds them (on ground the mob can
 * walk, not in water, moved up out of solid blocks, the best of ten by the mob's own preference), but within a cone of
 * the caller's width round a direction instead of vanilla's fixed quarter turn either side: a herd that should flow
 * one way needs its members' spots to lie that way.
 */
final class HerdPos {
    private HerdPos() {}

    /**
     * A spot up to {@code radius} out from {@code mob}, within {@code maxAngle} radians either side of {@code dir}
     * (horizontal), at most {@code yRange} up or down; null when none of ten tries is walkable.
     */
    static @Nullable Vec3 towards(PathfinderMob mob, int radius, int yRange, Vec3 dir, double maxAngle) {
        return towards(mob, radius, yRange, dir, maxAngle, 0);
    }

    /** As {@link #towards(PathfinderMob, int, int, Vec3, double)}, at least {@code minDistance} blocks from the mob (0.1.138). */
    static @Nullable Vec3 towards(PathfinderMob mob, int radius, int yRange, Vec3 dir, double maxAngle, int minDistance) {
        boolean restricted = GoalUtils.mobRestricted(mob, radius);
        BlockPos at = mob.blockPosition();
        int min2 = minDistance * minDistance;
        return RandomPos.generateRandomPos(mob, () -> {
            BlockPos p = RandomPos.generateRandomDirectionWithinRadians(mob.getRandom(), radius, yRange, 0, dir.x, dir.z, maxAngle);
            if (p == null) return null;
            BlockPos q = LandRandomPos.generateRandomPosTowardDirection(mob, radius, restricted, p);
            q = q == null ? null : LandRandomPos.movePosUpOutOfSolid(mob, q);
            if (q == null) return null;
            int dx = q.getX() - at.getX(), dz = q.getZ() - at.getZ();
            return dx * dx + dz * dz < min2 ? null : q;
        });
    }

    /** {@code v} turned by {@code radians} about the vertical axis. */
    static Vec3 turn(Vec3 v, double radians) {
        double c = Math.cos(radians), s = Math.sin(radians);
        return new Vec3(v.x * c - v.z * s, 0, v.x * s + v.z * c);
    }

    /**
     * {@code to} (unit, horizontal), or {@code from} turned towards it by at most {@code maxRadians} when the two are
     * further apart than that (0.1.138: a running member's way swings gradually).
     */
    static Vec3 turnTowards(Vec3 from, Vec3 to, double maxRadians) {
        double a = Math.atan2(from.z, from.x), b = Math.atan2(to.z, to.x);
        double d = b - a;
        while (d > Math.PI) d -= 2 * Math.PI;
        while (d < -Math.PI) d += 2 * Math.PI;
        if (Math.abs(d) <= maxRadians) return to;
        double c = a + Math.copySign(maxRadians, d);
        return new Vec3(Math.cos(c), 0, Math.sin(c));
    }

    /** {@code v} flattened and made unit length, or null when it has no horizontal part. */
    static @Nullable Vec3 flat(Vec3 v) {
        double l = Math.sqrt(v.x * v.x + v.z * v.z);
        return l < 1.0E-4 ? null : new Vec3(v.x / l, 0, v.z / l);
    }
}
