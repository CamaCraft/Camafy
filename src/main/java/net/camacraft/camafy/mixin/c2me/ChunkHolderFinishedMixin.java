package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;

/**
 * World generation close by gives a finished chunk that has been dropped nothing more to wait for: C2ME would break its
 * save off and not make it again ({@link C2meChunkSaves#isFinished}, patch {@code c2me_chunk_saves}). C2ME overwrites this
 * method, so the priority has to be above its mixin's.
 */
@Mixin(value = ChunkHolder.class, priority = 1500)
public abstract class ChunkHolderFinishedMixin {

    @Shadow
    private int ticketLevel;
    @Shadow
    private CompletableFuture<ChunkAccess> chunkToSave;

    @Inject(method = "addSaveDependency", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$nothingMoreToWaitFor(String what, CompletableFuture<?> step, CallbackInfo ci) {
        if (C2meChunkSaves.isFinished(ticketLevel, chunkToSave)) ci.cancel();
    }
}
