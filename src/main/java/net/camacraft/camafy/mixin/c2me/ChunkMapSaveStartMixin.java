package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A save C2ME puts off or breaks off is made when it starts it again ({@link C2meChunkSaves#asked}, patch
 * {@code c2me_chunk_saves}): C2ME has marked the chunk as saved by then. The method is C2ME's {@code asyncSave}, so the
 * priority has to be above its mixin's. It takes the place of a call of the game's, and Mixin gives such a method another
 * name when it adds it to the class: it is found by what it takes and returns.
 */
@Mixin(value = ChunkMap.class, priority = 1500)
public abstract class ChunkMapSaveStartMixin {

    @Shadow
    @Final
    ServerLevel level;

    @Inject(method = C2meChunkSaves.ASYNC_SAVE, at = @At("HEAD"), remap = false, require = 0)
    private void camafy$asked(ChunkMap map, ChunkAccess chunk, ChunkHolder holder, CallbackInfoReturnable<Boolean> cir) {
        C2meChunkSaves.asked(level, chunk);
    }

    /** The chunk is still being worked on: C2ME comes back to it when that is done. */
    @Inject(method = C2meChunkSaves.ASYNC_SAVE, at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;handleAsync(Ljava/util/function/BiFunction;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;",
            remap = false), remap = false, require = 0)
    private void camafy$putOff(ChunkMap map, ChunkAccess chunk, ChunkHolder holder, CallbackInfoReturnable<Boolean> cir) {
        C2meChunkSaves.putOff(chunk);
    }

    @Inject(method = C2meChunkSaves.ASYNC_SAVE, at = @At("RETURN"), remap = false, require = 0)
    private void camafy$answered(ChunkMap map, ChunkAccess chunk, ChunkHolder holder, CallbackInfoReturnable<Boolean> cir) {
        C2meChunkSaves.answered(level, chunk, cir.getReturnValueZ());
    }
}
