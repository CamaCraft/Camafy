package net.camacraft.camafy.compat.zps;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.SectionPos;

/**
 * Zero Point Systems reads its flames and rooms only in chunks that are there (patch {@code zps_flames_wait_for_no_chunk},
 * Camafy 0.1.156, {@code mixin.zps.ZpsRoomManagerChunkWaitMixin}).
 *
 * <p>Zero Point Systems 2.7.1 burns its flames once a second: for every flame it tracks it asks whether the block is loaded,
 * reads it and checks the air round it. It learns of a chunk's flames when the chunk is read, which for new land is while it
 * is still being generated, and the game's "is it loaded" says yes for a chunk that is still loading or generating (its
 * holder is there); the block read after it then waited on the server thread until the chunk was done. In a new world
 * beside a player exploring, that was a fifth of the server thread's time in the owner's profile of 2026-12-14 (TPS 10.9,
 * ticks up to 11 s). A chunk that is not there yet is skipped, as an unloaded one was; its flames are burnt on a later
 * pass, a second later.
 */
public final class ZpsChunks {
    public static final String PATCH = "zps_flames_wait_for_no_chunk";

    private ZpsChunks() {}

    /** Whether Zero Point Systems may read the block at a position now: its chunk is there, whole. */
    public static boolean mayRead(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return false;
        int cx = SectionPos.blockToSectionCoord(pos.getX()), cz = SectionPos.blockToSectionCoord(pos.getZ());
        if (!Patches.isOn(PATCH)) return level.getChunkSource().hasChunk(cx, cz);
        return level.getChunkSource().getChunkNow(cx, cz) != null;
    }
}
