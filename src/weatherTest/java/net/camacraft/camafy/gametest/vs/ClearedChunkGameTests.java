package net.camacraft.camafy.gametest.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.primitives.AABBd;
import org.joml.primitives.AABBdc;

import java.lang.reflect.Method;

/**
 * Valkyrien Skies 2.4.11 empties a ship's old shipyard chunks with its {@code clearChunk()} when the
 * ship changes dimension, heightmaps included, and leaves them loaded: a {@code setBlock} there threw
 * a NullPointerException until Camafy's {@code ClearedChunkHeightmapsMixin} primed them again
 * (Lively Lighting crashed there). This clears an ordinary chunk the same way, far from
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

    /** A ship far out of the world, or at no place at all: asking for the land under it ends, and there is none. */
    @GameTest(template = FLOOR, batch = "camafy_vs_out_of_the_world")
    public static void aShipOutOfTheWorldHasNoLandUnderIt(GameTestHelper helper) {
        if (!Ships.available()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        Method land;
        try {
            land = Class.forName("net.camacraft.camafy.compat.vs.impl.ContactProximity").getDeclaredMethod("inReachOfTerrain", ServerLevel.class, AABBdc.class);
            land.setAccessible(true);
            BlockPos here = helper.absolutePos(BlockPos.ZERO);
            if (!(boolean) land.invoke(null, level, new AABBd(here.getX(), here.getY() - 2, here.getZ(), here.getX() + 3, here.getY() + 2, here.getZ() + 3))) {
                helper.fail("no land under a ship that lies on it");
            }
        } catch (ReflectiveOperationException e) {
            helper.fail("the search for land can't be asked: " + e);
            return;
        }
        for (double far : new double[]{4.0e7, 2147483647.0, 3.0e9, -3.0e9, 1.0e30, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN}) {
            Object[] found = {null};
            Thread asks = new Thread(() -> {
                try {
                    found[0] = land.invoke(null, level, new AABBd(far, -200.0, far, far + 4.0, -190.0, far + 4.0));
                } catch (ReflectiveOperationException e) {
                    found[0] = e;
                }
            }, "land under a lost ship");
            asks.setDaemon(true);
            asks.start();
            try {
                asks.join(5000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (!Boolean.FALSE.equals(found[0])) helper.fail("land under a ship at " + far + ": " + (found[0] == null ? "the search never ended" : found[0]));
        }
        helper.succeed();
    }
}
