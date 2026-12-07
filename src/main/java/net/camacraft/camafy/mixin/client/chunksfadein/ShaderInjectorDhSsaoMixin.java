package net.camacraft.camafy.mixin.client.chunksfadein;

import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhShaders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Chunks Fade In 3.0.25's shader patches for Distant Horizons, fixed for DH 3.3 ({@link ChunksFadeInDhShaders},
 * {@link net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh}): its SSAO patch names DH 3.2's {@code TexCoord} (DH 3.3
 * calls the input {@code texCoord}), and its terrain patch takes DH's near clip out (0.1.63 puts it back: LODs showed
 * through non-full blocks a few blocks off).
 * The source is fixed as it leaves Chunks Fade In's own {@code ShaderInjector.get}, which every one of its patches goes
 * through. Plain Mixin, by name ({@code @Pseudo}: nothing here needs Chunks Fade In to compile), applied only while
 * Camafy repairs Chunks Fade In for DH 3.3 or 3.4 ({@code CamafyMixinPlugin}; DH 3.4's terrain and SSAO shaders keep
 * what both fixes look for).
 */
@Pseudo
@Mixin(targets = "com.koteinik.chunksfadein.core.ShaderInjector", remap = false)
public abstract class ShaderInjectorDhSsaoMixin {

    @Inject(method = "get(Ljava/lang/String;)Ljava/lang/String;", at = @At("RETURN"), cancellable = true, remap = false)
    private void camafy$dh33SsaoInput(String code, CallbackInfoReturnable<String> cir) {
        String patched = cir.getReturnValue();
        String fixed = ChunksFadeInDhShaders.fix(patched);
        if (fixed != patched) cir.setReturnValue(fixed);
    }
}
