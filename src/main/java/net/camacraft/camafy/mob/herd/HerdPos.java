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
        boolean restricted = GoalUtils.mobRestricted(mob, radius);
        return RandomPos.generateRandomPos(mob, () -> {
            BlockPos p = RandomPos.generateRandomDirectionWithinRadians(mob.getRandom(), radius, yRange, 0, dir.x, dir.z, maxAngle);
            if (p == null) return null;
            BlockPos q = LandRandomPos.generateRandomPosTowardDirection(mob, radius, restricted, p);
            return q == null ? null : LandRandomPos.movePosUpOutOfSolid(mob, q);
        });
    }

    /** {@code v} turned by {@code radians} about the vertical axis. */
    static Vec3 turn(Vec3 v, double radians) {
        double c = Math.cos(radians), s = Math.sin(radians);
        return new Vec3(v.x * c - v.z * s, 0, v.x * s + v.z * c);
    }

    /** {@code v} flattened and made unit length, or null when it has no horizontal part. */
    static @Nullable Vec3 flat(Vec3 v) {
        double l = Math.sqrt(v.x * v.x + v.z * v.z);
        return l < 1.0E-4 ? null : new Vec3(v.x / l, 0, v.z / l);
    }
}
