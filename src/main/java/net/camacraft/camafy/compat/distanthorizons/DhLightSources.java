package net.camacraft.camafy.compat.distanthorizons;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The light sources of a chunk as Distant Horizons asks for them (patch {@code dh_chunk_garbage}). The game's own search makes
 * a new position for every block of every section that holds a light source, and hands out every source. This one makes none,
 * and leaves out a source closed in by blocks that let no light through: its light never leaves its own block. In a dimension
 * whose ground shines by itself a chunk has tens of thousands of such sources, and the lists of them filled the memory.
 */
public final class DhLightSources {
    private DhLightSources() {}

    /** The same sources in the same order as {@code ChunkAccess.findLights}, without the buried ones. */
    public static void find(ChunkAccess chunk, BiConsumer<BlockPos, BlockState> consumer) {
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        Predicate<BlockState> shines = state -> state.getLightEmission(chunk, BlockPos.ZERO) != 0;
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section == null || section.hasOnlyAir() || !section.maybeHas(shines)) continue;
            int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            LevelChunkSection below = index > 0 ? sections[index - 1] : null, above = index + 1 < sections.length ? sections[index + 1] : null;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        at.set(x0 + x, y0 + y, z0 + z);
                        if (state.getLightEmission(chunk, at) == 0 || buried(section, below, above, x, y, z)) continue;
                        consumer.accept(at, state);
                    }
                }
            }
        }
    }

    private static boolean buried(LevelChunkSection section, @Nullable LevelChunkSection below, @Nullable LevelChunkSection above, int x, int y, int z) {
        // what lies beside it in the next chunk is not known here: such a source stays
        if (x == 0 || x == 15 || z == 0 || z == 15) return false;
        return stops(section.getBlockState(x - 1, y, z)) && stops(section.getBlockState(x + 1, y, z))
                && stops(section.getBlockState(x, y, z - 1)) && stops(section.getBlockState(x, y, z + 1))
                && (y > 0 ? stops(section.getBlockState(x, y - 1, z)) : below != null && stops(below.getBlockState(x, 15, z)))
                && (y < 15 ? stops(section.getBlockState(x, y + 1, z)) : above != null && stops(above.getBlockState(x, 0, z)));
    }

    /** Whether no light gets through a block of this state from any side. */
    private static boolean stops(BlockState state) {
        return state.canOcclude() && state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 15;
    }
}
