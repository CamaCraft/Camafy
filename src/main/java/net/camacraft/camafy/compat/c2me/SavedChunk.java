package net.camacraft.camafy.compat.c2me;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.ticks.LevelChunkTicks;

import javax.annotation.Nullable;

/**
 * A chunk as it was saved last, for a look at its blocks, liquids, heights and biomes. The world doesn't know it: nothing
 * ticks in it, it holds no block entities, and what is changed in it is gone with it. {@code ChunkSerializer.read} is no
 * use for that, since it also tells the light engine, the points of interest and other mods that the chunk is loading.
 */
public final class SavedChunk {

    private static final Codec<PalettedContainer<BlockState>> STATES = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC,
            PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());

    private SavedChunk() {
    }

    /** From what {@code ChunkSerializer.write} made of it. All air for null, a chunk that was never made. */
    public static LevelChunk of(ServerLevel level, ChunkPos pos, @Nullable CompoundTag saved) {
        LevelChunkSection[] sections = new LevelChunkSection[level.getSectionsCount()];
        if (saved != null) {
            Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
            Holder<Biome> plains = biomes.getHolderOrThrow(Biomes.PLAINS);
            Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec = PalettedContainer.codecRO(biomes.asHolderIdMap(), biomes.holderByNameCodec(),
                    PalettedContainer.Strategy.SECTION_BIOMES, plains);
            ListTag list = saved.getList(ChunkSerializer.SECTIONS_TAG, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag one = list.getCompound(i);
                int at = level.getSectionIndexFromSectionY(one.getByte("Y"));
                if (at < 0 || at >= sections.length || !one.contains("block_states", Tag.TAG_COMPOUND)) continue;
                PalettedContainer<BlockState> states = STATES.parse(NbtOps.INSTANCE, one.getCompound("block_states")).resultOrPartial(why -> {
                }).orElse(null);
                if (states == null) continue;
                PalettedContainerRO<Holder<Biome>> biome = one.contains("biomes", Tag.TAG_COMPOUND)
                        ? biomeCodec.parse(NbtOps.INSTANCE, one.getCompound("biomes")).resultOrPartial(why -> {
                        }).orElse(null) : null;
                sections[at] = new LevelChunkSection(states, biome != null ? biome
                        : new PalettedContainer<>(biomes.asHolderIdMap(), plains, PalettedContainer.Strategy.SECTION_BIOMES));
            }
        }
        LevelChunk chunk = new LevelChunk(level, pos, UpgradeData.EMPTY, new LevelChunkTicks<>(), new LevelChunkTicks<>(), 0L, sections, null, null);
        if (saved == null) return chunk;
        CompoundTag heights = saved.getCompound(ChunkSerializer.HEIGHTMAPS_TAG);
        for (Heightmap.Types type : ChunkStatus.FULL.heightmapsAfter()) {
            if (heights.contains(type.getSerializationKey(), Tag.TAG_LONG_ARRAY)) chunk.setHeightmap(type, heights.getLongArray(type.getSerializationKey()));
        }
        return chunk;
    }
}
