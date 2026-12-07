package net.camacraft.camafy.mixin.client.distanthorizons.chunksfadein;

import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhLods;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.4's terrain program drawing a pass, for Chunks Fade In ({@link ChunksFadeInDhLods}, 0.1.145): the
 * LOD sections' fades go to this program (or a shader pack's LOD programs) only while it draws. Chunks Fade In's own
 * hook into this loop ({@code GlDhTerrainShaderProgramMixin_forge.modifyRender}, which names DH 3.3's local) is taken out
 * on DH 3.4 by {@code ChunksFadeInDhAdjuster}. By name ({@code @Pseudo}); applied only while Camafy repairs Chunks Fade
 * In's DH support on DH 3.4 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.terrain.GlDhTerrainShaderProgram_forge", remap = false)
public abstract class TerrainProgramCfiMixin {
    @Inject(method = "render(Lcom/seibel/distanthorizons/core/render/RenderParam;Lcom/seibel/distanthorizons/api/enums/rendering/EDhApiTerrainRenderPass;Lcom/seibel/distanthorizons/api/objects/util/IDhApiReadOnlyList;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void camafy$cfiPassStart(CallbackInfo ci) {
        ChunksFadeInDhLods.passStart(this);
    }

    @Inject(method = "render(Lcom/seibel/distanthorizons/core/render/RenderParam;Lcom/seibel/distanthorizons/api/enums/rendering/EDhApiTerrainRenderPass;Lcom/seibel/distanthorizons/api/objects/util/IDhApiReadOnlyList;)V",
            at = @At("RETURN"), remap = false, require = 0)
    private void camafy$cfiPassEnd(CallbackInfo ci) {
        ChunksFadeInDhLods.passEnd();
    }
}
