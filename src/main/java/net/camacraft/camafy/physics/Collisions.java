package net.camacraft.camafy.physics;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * "Would a box here be blocked?" probes, for wall, ledge, step and ground checks.
 *
 * <p>Two different questions that are easy to mix up. {@link #blocked} is vanilla's
 * {@code !noCollision(box)} and so also counts hard entities (boats, shulkers, minecarts);
 * {@link #blockedByBlocks} counts block collision shapes only. Neither sees Valkyrien Skies
 * ship blocks, which live outside the world grid; ask Camafy's ship utilities for those.
 */
public final class Collisions {
    private Collisions() {}

    /**
     * Whether anything solid overlaps the box: block collision shapes and hard entities, as
     * vanilla's {@code noCollision(box)} judges it. What WallJump's {@code collidesWithBlock} did.
     */
    public static boolean blocked(CollisionGetter level, AABB box) {
        return !level.noCollision(box);
    }

    /**
     * Whether any block collision shape overlaps the box, ignoring entities and the world
     * border. {@code entity} sets the collision context (scaffolding, powder snow and the like
     * collide differently per entity); null uses the empty context.
     */
    public static boolean blockedByBlocks(CollisionGetter level, @Nullable Entity entity, AABB box) {
        for (VoxelShape shape : level.getBlockCollisions(entity, box)) {
            if (!shape.isEmpty()) return true;
        }
        return false;
    }
}
