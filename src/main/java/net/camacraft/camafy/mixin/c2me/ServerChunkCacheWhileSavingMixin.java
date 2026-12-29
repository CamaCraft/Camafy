package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A block entity that asks for a block while C2ME's thread saves it gets a chunk that is in memory as it is, and any
 * other as it was saved last. A load could wait for this very save ({@link C2meChunkSaves#asWritten},
 * {@link C2meChunkSaves#asSaved}, patch {@code c2me_chunk_saves}). On the game's own thread a chunk that isn't in memory
 * leaves the block entity to C2ME's ({@link C2meChunkSaves#whileDrafting}). C2ME answers questions from other threads at the head
 * of the same method, so the priority has to be below its mixin's; its own method for them is marked {@code @Final}, and
 * Mixin lets nobody else into that.
 */
@Mixin(value = ServerChunkCache.class, priority = 900)
public abstract class ServerChunkCacheWhileSavingMixin {

    @Shadow
    @Final
    ServerLevel level;
    @Shadow
    @Final
    private Thread mainThread;
    @Shadow
    @Final
    public ChunkMap chunkMap;

    @Shadow
    @Nullable
    private ChunkHolder getVisibleChunkIfPresent(long chunk) {
        throw new AssertionError();
    }

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$whileSaving(int x, int z, ChunkStatus status, boolean load, CallbackInfoReturnable<ChunkAccess> cir) {
        if (Thread.currentThread() == mainThread) {
            if (C2meChunkSaves.isDrafting()) cir.setReturnValue(C2meChunkSaves.whileDrafting(level, x, z, getVisibleChunkIfPresent(ChunkPos.asLong(x, z)), load));
            return;
        }
        if (!C2meChunkSaves.isAsking()) return;
        ChunkAccess chunk = C2meChunkSaves.asWritten(level, x, z, getVisibleChunkIfPresent(ChunkPos.asLong(x, z)));
        if (chunk == null && load) chunk = C2meChunkSaves.asSaved(level, new ChunkPos(x, z), (C2meChunkSaves.Store) chunkMap);
        cir.setReturnValue(chunk);
    }
}
