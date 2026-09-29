package net.camacraft.camafy.compat.vs;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Block reads that never load a chunk, nor wait for one: {@link Level#getBlockState} on a server
 * loads (or even generates) a missing chunk synchronously, and a probe mapped into ship space can
 * land in shipyard chunks that aren't the ship's. Only a chunk that is fully loaded now is read
 * ({@code getChunkNow}); {@code getChunk(x, z, false)} still waits for one that is on its way in,
 * and a server whose chunk IO is backed up stalled for seconds (41 s once) near ships. A chunk
 * that isn't there reads as air. Remembers the last chunk, since scans walk neighbouring cells.
 * For one scan on the level's own thread.
 */
final class LoadedBlocks {
    private final Level level;
    @Nullable
    private LevelChunk chunk;
    private int chunkX;
    private int chunkZ;
    private boolean cached;

    LoadedBlocks(Level level) {
        this.level = level;
    }

    BlockState get(BlockPos pos) {
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        if (!cached || x != chunkX || z != chunkZ) {
            chunk = level.getChunkSource().getChunkNow(x, z);
            chunkX = x;
            chunkZ = z;
            cached = true;
        }
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }
}
