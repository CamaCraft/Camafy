package net.camacraft.camafy.mixin.client.distanthorizons.chunksfadein;

import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhLods;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.4's SSAO apply shader, for Chunks Fade In ({@link ChunksFadeInDhLods}, 0.1.145): its fade texture
 * on its unit and the apply pass blended by it, where its {@code SSAOApplyShaderMixin_forge} did it on DH 3.3 (left out
 * on 3.4, as the SSAO shader's). By name ({@code @Pseudo}); applied only while Camafy repairs Chunks Fade In's DH support
 * on DH 3.4 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.postProcessing.ssao.GlDhSSAOApplyShader_forge", remap = false)
public abstract class SsaoApplyShaderCfiMixin {
    @Inject(method = "onApplyUniforms(Lcom/seibel/distanthorizons/core/render/RenderParam;)V", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$cfiApplyUniforms(CallbackInfo ci) {
        ChunksFadeInDhLods.ssaoApplyUniforms();
    }

    @Inject(method = "onRender(Lcom/seibel/distanthorizons/core/render/RenderParam;)V", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$cfiApplyTexture(CallbackInfo ci) {
        ChunksFadeInDhLods.ssaoApplyTexture();
    }

    @Inject(method = "onRender(Lcom/seibel/distanthorizons/core/render/RenderParam;)V",
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/common/render/openGl/postProcessing/GlScreenQuad;render()V", remap = false),
            remap = false, require = 0)
    private void camafy$cfiApplyBlend(CallbackInfo ci) {
        ChunksFadeInDhLods.ssaoApplyBlend();
    }
}
