package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** When one of C2ME's threads writes a chunk, and which ({@link C2meChunkSaves}, patch {@code c2me_chunk_saves}). By name. */
@Pseudo
@Mixin(targets = "com.ishland.c2me.threading.chunkio.common.AsyncSerializationManager", remap = false)
public abstract class C2meSaveTurnMixin {

    @Inject(method = "push", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$begins(@Coerce Object save, CallbackInfo ci) {
        C2meChunkSaves.begins(save);
    }

    @Inject(method = "pop", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$ends(@Coerce Object save, CallbackInfo ci) {
        C2meChunkSaves.ends(save);
    }
}
