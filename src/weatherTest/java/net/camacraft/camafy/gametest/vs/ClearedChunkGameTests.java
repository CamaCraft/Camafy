package net.camacraft.camafy.gametest.vs;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;

/**
 * Valkyrien Skies 2.4.11 empties a ship's old shipyard chunks with its {@code clearChunk()} when the
 * ship changes dimension, heightmaps included, and leaves them loaded: a {@code setBlock} there threw
 * a NullPointerException until Camafy's {@code ClearedChunkHeightmapsMixin} primed them again (the
 * owner's Lively Lighting crashes of 2026-10-01). This clears an ordinary chunk the same way, far from
 * every test plot, and writes into it. VS is on the dev runtime; without it (or {@code clearChunk})
 * there's nothing to test.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ClearedChunkGameTests {
    private static final String FLOOR = "weather_floor";
    private static final Heightmap.Types[] WRITE_HEIGHTMAPS = {
            Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE};

    @GameTest(template = FLOOR, batch = "camafy_vs_chunks")
    public static void aChunkValkyrienSkiesClearedTakesBlocksAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int chunkX = (origin.getX() >> 4) + 48;
        int chunkZ = (origin.getZ() >> 4) + 48;
        LevelChunk chunk = level.getChunk(chunkX, chunkZ);

        Method clear;
        try {
            clear = chunk.getClass().getMethod("clearChunk");
        } catch (NoSuchMethodException e) {
            helper.succeed(); // no Valkyrien Skies on this runtime: nothing to fix
            return;
        }
        boolean fixApplied = false;
        for (Method m : LevelChunk.class.getDeclaredMethods()) {
            if (m.getName().contains("primeHeightmapsAfterClear")) fixApplied = true;
        }
        if (!fixApplied) helper.fail("Camafy's ClearedChunkHeightmapsMixin isn't in LevelChunk (is VS not 2.4.11?)");

        try {
            clear.invoke(chunk);
        } catch (ReflectiveOperationException e) {
            helper.fail("clearChunk failed: " + e);
            return;
        }
        for (Heightmap.Types type : WRITE_HEIGHTMAPS) {
            if (!chunk.hasPrimedHeightmap(type)) helper.fail("after clearChunk the chunk has no " + type + " heightmap");
        }

        BlockPos pos = new BlockPos(chunkX * 16 + 8, level.getMinBuildHeight() + 8, chunkZ * 16 + 8);
        try {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        } catch (RuntimeException e) {
            helper.fail("setBlock into the cleared chunk threw " + e);
            return;
        }
        if (!level.getBlockState(pos).is(Blocks.STONE)) helper.fail("the block didn't go in: " + level.getBlockState(pos));
        if (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, 8, 8) != pos.getY()) {
            helper.fail("the heightmap didn't follow the block: " + chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, 8, 8)
                    + " for a block at y " + pos.getY());
        }
        helper.succeed();
    }
}
