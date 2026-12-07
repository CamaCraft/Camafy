package net.camacraft.camafy.mixin.client.distanthorizons;

import com.seibel.distanthorizons.api.interfaces.override.rendering.IDhApiShaderProgram;
import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhUniforms;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.3 or 3.4 has just chosen the frame's LOD program (its own, Colorful Lighting's colored-LOD program, a shader
 * pack's): Chunks Fade In's per-LOD uniform is kept to DH's own program ({@link ChunksFadeInDhUniforms},
 * {@code render.chunksFadeInLodUniformsOnDhProgramOnly}). By name ({@code @Pseudo}): the Forge half of DH's jar; applied
 * only while Camafy repairs Chunks Fade In's DH support and not with
 * {@code -Dcamafy.chunksFadeInLodUniformsOnDhProgramOnly=false} ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.67
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.GlDhMetaRenderer_forge", remap = false)
public abstract class DhMetaRendererFrameProgramMixin {
    private static final String CAMAFY$TERRAIN_RENDERER = "com.seibel.distanthorizons.common.render.openGl.GlDhTerrainRenderer_forge";

    @Shadow(remap = false)
    public IDhApiShaderProgram shaderProgramForThisFrame;

    @Inject(method = "runRenderPassSetup", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$frameProgramChosen(CallbackInfo ci) {
        ChunksFadeInDhUniforms.frameProgram(shaderProgramForThisFrame, CAMAFY$TERRAIN_RENDERER);
    }
}
