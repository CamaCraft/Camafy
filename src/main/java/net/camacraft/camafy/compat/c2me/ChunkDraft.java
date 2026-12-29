package net.camacraft.camafy.compat.c2me;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.ChunkDataEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * What the game's own thread writes of a chunk before C2ME's takes over ({@link C2meChunkSaves}). The world drops the chunk
 * right after C2ME has noted it, and with that its block entities give up their capabilities. One that keeps its items,
 * energy or owner in there would be saved without them. Mods also add data of their own to a chunk that is saved
 * ({@link ChunkDataEvent.Save}), and C2ME doesn't tell them about it.
 *
 * <p>No look at a block may load anything meanwhile: a block entity that asks for a chunk that isn't in memory is left to
 * C2ME's thread.</p>
 */
public final class ChunkDraft {

    private static final Logger LOG = LoggerFactory.getLogger("Camafy");
    private static final String FORGE_CAPS = "ForgeCaps";

    private final Map<BlockEntity, CompoundTag> blockEntities;
    private final CompoundTag extra;

    private ChunkDraft(Map<BlockEntity, CompoundTag> blockEntities, CompoundTag extra) {
        this.blockEntities = blockEntities;
        this.extra = extra;
    }

    /** On the game's thread, before the chunk is dropped. */
    static ChunkDraft of(ServerLevel level, ChunkAccess chunk, Collection<BlockEntity> blockEntities) {
        Map<BlockEntity, CompoundTag> saved = new IdentityHashMap<>();
        for (BlockEntity one : blockEntities) {
            CompoundTag tag = C2meChunkSaves.withoutLoading(one::saveWithFullMetadata);
            if (tag != null) saved.put(one, tag);
        }
        CompoundTag extra = new CompoundTag();
        try {
            if (chunk instanceof LevelChunk finished) {
                CompoundTag capabilities = finished.writeCapsToNBT();
                if (capabilities != null) extra.put(FORGE_CAPS, capabilities);
            }
            LevelAccessor world = chunk.getWorldForge();
            MinecraftForge.EVENT_BUS.post(new ChunkDataEvent.Save(chunk, world != null ? world : level, extra));
        } catch (Exception | LinkageError e) {
            LOG.error("Camafy: a mod threw while its data for chunk {} was saved", chunk.getPos(), e);
        }
        return new ChunkDraft(saved, extra);
    }

    /** Null for a block entity that is left to C2ME's thread. */
    @Nullable
    CompoundTag of(BlockEntity blockEntity) {
        return blockEntities.get(blockEntity);
    }

    /** What Forge and other mods save with the chunk. */
    void addTo(CompoundTag written) {
        for (String key : extra.getAllKeys()) written.put(key, extra.get(key));
    }
}
