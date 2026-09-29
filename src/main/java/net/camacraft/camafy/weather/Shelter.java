package net.camacraft.camafy.weather;

import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Whether something is out under the sky, for weather hazards (hail, acid rain, sunstroke) and
 * sounds. The rule is vanilla's own for rain ({@code Level.isRainingAt}): nothing that blocks motion
 * above the block (leaves and glass shelter, as they keep the rain off), plus the hull of a Valkyrien
 * Skies ship overhead, which vanilla's heightmap can't see. The ship check costs a box test against
 * the loaded ships and, only when one is above, one ray. Never loads a chunk: an unloaded position
 * counts as sheltered.
 */
public final class Shelter {
    /** How far up a ship still shelters, blocks. */
    public static final double SHIP_RANGE = 64.0;

    private Shelter() {}

    /** Whether rain would fall on the block (ignoring whether it rains). */
    public static boolean isExposed(Level level, BlockPos pos) {
        return isExposed(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    /** Whether rain would fall at the point (ignoring whether it rains). */
    public static boolean isExposed(Level level, double x, double y, double z) {
        int bx = Mth.floor(x), by = Mth.floor(y), bz = Mth.floor(z);
        // only a chunk loaded right now: hasChunkAt passes one still loading, and reading it then waits for it
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null) return false;
        if (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx & 15, bz & 15) + 1 > by) return false;
        return !underShip(level, x, y, z);
    }

    /** Whether the top of the entity (its head) is out under the sky. */
    public static boolean isExposed(Entity entity) {
        AABB box = entity.getBoundingBox();
        return isExposed(entity.level(), entity.getX(), box.maxY - 0.01, entity.getZ());
    }

    public static boolean isSheltered(Entity entity) {
        return !isExposed(entity);
    }

    /** Whether a Valkyrien Skies ship hangs over the point (within {@link #SHIP_RANGE} blocks). False without VS. */
    public static boolean underShip(Level level, double x, double y, double z) {
        if (!Ships.available()) return false;
        AABB column = new AABB(x - 0.25, y, z - 0.25, x + 0.25, y + SHIP_RANGE, z + 0.25);
        if (!Ships.anyIntersecting(level, column)) return false;
        Vec3 from = new Vec3(x, y + 0.05, z);
        Vec3 to = new Vec3(x, y + SHIP_RANGE, z);
        return Ships.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null)).getType() == HitResult.Type.BLOCK;
    }
}
