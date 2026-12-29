package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What Forge and other mods save with a chunk goes into what C2ME's thread has written of it
 * ({@link net.camacraft.camafy.compat.c2me.ChunkDraft}, patch {@code c2me_chunk_saves}).
 */
@Mixin(ChunkSerializer.class)
public abstract class ChunkSerializerDraftMixin {

    @Inject(method = "write", at = @At("RETURN"), require = 0)
    private static void camafy$whatTheGameWrote(ServerLevel level, ChunkAccess chunk, CallbackInfoReturnable<CompoundTag> cir) {
        C2meChunkSaves.complete(cir.getReturnValue());
    }
}
