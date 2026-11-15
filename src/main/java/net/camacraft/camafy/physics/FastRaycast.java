package net.camacraft.camafy.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Raycast fast paths for hot loops that fire many rays per entity per tick.
 *
 * <p>{@link Level#clip} is wrapped by Valkyrien Skies (and possibly other mods), which makes
 * each ray several times the cost of the vanilla traversal, and every {@link ClipContext}
 * builds an entity collision context that reads synched entity data behind a lock. These
 * methods let a caller (a) prove cheaply that no ray can hit anything and fire none, and
 * (b) when rays do fire away from any ship, run the exact vanilla traversal with one shared
 * {@link CollisionContext} and no per-ray allocations.
 *
 * <p>Ship blocks live outside the world grid and are invisible to both: a caller that may be
 * near a ship must check for ships separately (Camafy's ship utilities) and use the ordinary
 * {@code Level.clip} there.
 */
public final class FastRaycast {
    /**
     * Above this many block cells the sweep test gives up and says "might hit" rather than
     * scanning, which bounds its cost for huge entities or extreme speeds.
     */
    private static final int MAX_SWEEP_CELLS = 128;

    private FastRaycast() {}

    /**
     * Whether any ray inside {@code swept} could hit a block or fluid. Every cell a clip
     * traverses lies inside the swept volume, so if all of them are air no clip can hit and the
     * rays can be skipped. Conservative: true when the volume is too big to scan cheaply. A chunk that is not loaded
     * in full counts as empty and is never loaded or waited for.
     */
    public static boolean mayHitAnything(Level level, AABB swept) {
        int minX = Mth.floor(swept.minX);
        int minY = Mth.floor(swept.minY);
        int minZ = Mth.floor(swept.minZ);
        int maxX = Mth.floor(swept.maxX);
        int maxY = Mth.floor(swept.maxY);
        int maxZ = Mth.floor(swept.maxZ);

        long cells = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (cells > MAX_SWEEP_CELLS) {
            return true;
        }

        // read only chunks that are there in full: Level.getBlockState waits on the server thread for a chunk that is
        // still being generated (seconds beside a player flying into new land), and nothing can be hit in one
        net.minecraft.world.level.chunk.ChunkSource chunks = level.getChunkSource();
        net.minecraft.world.level.chunk.LevelChunk chunk = null;
        int chunkX = Integer.MIN_VALUE;
        int chunkZ = Integer.MIN_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            int cx = pos.getX() >> 4;
            int cz = pos.getZ() >> 4;
            if (cx != chunkX || cz != chunkZ) {
                chunkX = cx;
                chunkZ = cz;
                chunk = chunks.getChunkNow(cx, cz);
            }
            if (chunk != null && !chunk.getBlockState(pos).isAir()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The same hit as {@code level.clip(new ClipContext(from, to, COLLIDER, SOURCE_ONLY,
     * entity))}, without the per-ray context construction and without other mods' clip
     * wrappers. Only valid once the caller knows no ship is within the ray's reach.
     *
     * @param shapeContext one {@code CollisionContext.of(entity)}, reused across the rays
     */
    public static BlockHitResult clip(Level level, Vec3 from, Vec3 to, CollisionContext shapeContext) {
        return BlockGetter.traverseBlocks(from, to, null, (unused, pos) -> {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                return null;
            }

            VoxelShape blockShape = ClipContext.Block.COLLIDER.get(state, level, pos, shapeContext);
            BlockHitResult blockHit = level.clipWithInteractionOverride(from, to, pos, blockShape, state);

            FluidState fluid = state.getFluidState();
            BlockHitResult fluidHit = ClipContext.Fluid.SOURCE_ONLY.canPick(fluid)
                    ? fluid.getShape(level, pos).clip(from, to, pos)
                    : null;

            double blockDist = blockHit == null ? Double.MAX_VALUE : from.distanceToSqr(blockHit.getLocation());
            double fluidDist = fluidHit == null ? Double.MAX_VALUE : from.distanceToSqr(fluidHit.getLocation());
            return blockDist <= fluidDist ? blockHit : fluidHit;
        }, unused -> {
            Vec3 back = from.subtract(to);
            return BlockHitResult.miss(to, Direction.getNearest(back.x, back.y, back.z), BlockPos.containing(to));
        });
    }
}
