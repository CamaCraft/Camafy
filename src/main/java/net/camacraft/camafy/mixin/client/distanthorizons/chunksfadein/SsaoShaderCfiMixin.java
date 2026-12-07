package net.camacraft.camafy.mixin.client.distanthorizons.chunksfadein;

import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhLods;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.4's SSAO shader, for Chunks Fade In ({@link ChunksFadeInDhLods}, 0.1.145): its fade and DH's colour
 * texture on the units Chunks Fade In's SSAO patch samples, where its {@code SSAOShaderMixin_forge} did it on DH 3.3 (left
 * out on 3.4: DH 3.4 renamed the parameter type of {@code onApplyUniforms}). By name ({@code @Pseudo}); applied only
 * while Camafy repairs Chunks Fade In's DH support on DH 3.4 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.postProcessing.ssao.GlDhSSAOShader_forge", remap = false)
public abstract class SsaoShaderCfiMixin {
    @Inject(method = "onApplyUniforms(Lcom/seibel/distanthorizons/core/render/RenderParam;)V", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$cfiSsaoUniforms(CallbackInfo ci) {
        ChunksFadeInDhLods.ssaoUniforms();
    }

    @Inject(method = "onRender(Lcom/seibel/distanthorizons/core/render/RenderParam;)V", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$cfiSsaoTextures(CallbackInfo ci) {
        ChunksFadeInDhLods.ssaoTextures();
    }
}
