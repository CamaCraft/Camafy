package net.camacraft.camafy.gametest.c2me;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.c2me.SavedChunk;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** A chunk read back from its saved data for a look at its blocks ({@link SavedChunk}). C2ME itself isn't in this world. */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class SavedChunkGameTests {
    private static final String FLOOR = "weather_floor";

    /** Every block, liquid, height and biome is the chunk's own, and looking doesn't change or load anything. */
    @GameTest(template = FLOOR, batch = "camafy", timeoutTicks = 100)
    public static void aSavedChunkReadsLikeTheChunkItself(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP).setValue(SlabBlock.WATERLOGGED, true);
        level.setBlock(at, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
        level.setBlock(at.above(), slab, 2);
        level.setBlock(at.above(30), Blocks.CHEST.defaultBlockState(), 3);
        LevelChunk own = level.getChunkAt(at);
        int loaded = level.getChunkSource().getLoadedChunksCount();
        LevelChunk read = SavedChunk.of(level, own.getPos(), ChunkSerializer.write(level, own));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = level.getMinBuildHeight(); y < level.getMaxBuildHeight(); y++) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            pos.set(own.getPos().getMinBlockX() + x, y, own.getPos().getMinBlockZ() + z);
            if (read.getBlockState(pos) != own.getBlockState(pos)) helper.fail(pos.toShortString() + " reads as " + read.getBlockState(pos) + ", it is " + own.getBlockState(pos));
        }
        if (read.getFluidState(at.above()).getType() != Fluids.WATER) helper.fail("the water in the slab is gone");
        for (Heightmap.Types type : Heightmap.Types.values()) {
            if (type.keepAfterWorldgen() && read.getHeight(type, at.getX() & 15, at.getZ() & 15) != own.getHeight(type, at.getX() & 15, at.getZ() & 15))
                helper.fail(type + ": height " + read.getHeight(type, at.getX() & 15, at.getZ() & 15) + ", it is " + own.getHeight(type, at.getX() & 15, at.getZ() & 15));
        }
        if (!read.getNoiseBiome(at.getX() >> 2, at.getY() >> 2, at.getZ() >> 2).equals(own.getNoiseBiome(at.getX() >> 2, at.getY() >> 2, at.getZ() >> 2)))
            helper.fail("another biome");
        read.setBlockState(at, Blocks.STONE.defaultBlockState(), false);
        if (!level.getBlockState(at).is(Blocks.GOLD_BLOCK)) helper.fail("the world changed with the copy");
        if (level.getChunkAt(at) != own || level.getChunkSource().getLoadedChunksCount() != loaded) helper.fail("the world's chunks changed");
        helper.succeed();
    }

    /** A chunk that was never made holds nothing, and broken data cost no more than their own part of the chunk. */
    @GameTest(template = FLOOR, batch = "camafy", timeoutTicks = 100)
    public static void aChunkWithoutDataIsAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlock(at, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
        LevelChunk own = level.getChunkAt(at);
        if (!SavedChunk.of(level, own.getPos(), null).getBlockState(at).isAir()) helper.fail("a chunk without data isn't air");
        CompoundTag saved = ChunkSerializer.write(level, own);
        int broken = level.getSectionYFromSectionIndex(level.getSectionsCount() - 1);
        saved.getList("sections", 10).forEach(tag -> {
            CompoundTag one = (CompoundTag) tag;
            if (one.getByte("Y") == broken) one.putString("block_states", "no blocks");
        });
        LevelChunk read = SavedChunk.of(level, own.getPos(), saved);
        if (!read.getBlockState(at).is(Blocks.GOLD_BLOCK)) helper.fail("the good part of the chunk was lost with the broken one");
        if (!read.getBlockState(new BlockPos(at.getX(), level.getMaxBuildHeight() - 1, at.getZ())).isAir()) helper.fail("the broken part isn't air");
        helper.succeed();
    }
}
