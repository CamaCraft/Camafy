package net.camacraft.camafy.mixin.client.distanthorizons;

import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDh35;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The vertex shader's text on its way into a Distant Horizons 3.5 program, after Chunks Fade In has added its lines
 * ({@link ChunksFadeInDh35}). Priority 1100: applied after Chunks Fade In's own hook on the same argument, so this one
 * sees its result. By name ({@code @Pseudo}); applied only with Chunks Fade In beside Distant Horizons 3.5
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.glObject.shader.GlShaderProgram", priority = 1100, remap = false)
public abstract class DhShaderProgramCfiSourceMixin {
    @ModifyArg(method = "<init>(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/common/render/openGl/glObject/shader/GlShader;<init>(ILjava/lang/String;)V", ordinal = 0),
            remap = false, require = 0)
    private String camafy$vertexSourceForDh35(String source) {
        return ChunksFadeInDh35.vertexSource(source);
    }
}
