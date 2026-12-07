package net.camacraft.camafy.mixin.client.distanthorizons.chunksfadein;

import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhLods;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.4's LOD pass, for Chunks Fade In ({@link ChunksFadeInDhLods}, 0.1.145): its fade target attached
 * before DH's first opaque LOD pass, and DH's picture copied for fading vanilla chunks once DH's pass is cleaned up, where
 * Chunks Fade In's {@code IrisLodRendererMixin} / {@code NoIrisLodRendererMixin} did it on DH 3.3 (left out on 3.4).
 * By name ({@code @Pseudo}); applied only while Camafy repairs Chunks Fade In's DH support on DH 3.4
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.LodRenderer", remap = false)
public abstract class LodRendererCfiMixin {
    private static final String CAMAFY$META_RENDERER = "com.seibel.distanthorizons.common.render.openGl.GlDhMetaRenderer_forge";

    @Inject(method = "renderTerrain(Lcom/seibel/distanthorizons/core/render/RenderParam;Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V",
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/core/render/renderer/LodRenderer;renderTerrain(Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/IDhApiTerrainRenderer;Lcom/seibel/distanthorizons/core/render/RenderBufferHandler;Lcom/seibel/distanthorizons/core/render/RenderParam;Lcom/seibel/distanthorizons/api/enums/rendering/EDhApiTerrainRenderPass;)V",
                    ordinal = 0, remap = false),
            remap = false, require = 0)
    private void camafy$cfiFadeTarget(CallbackInfo ci) {
        ChunksFadeInDhLods.beforeOpaqueLods();
    }

    @Inject(method = "renderTerrain(Lcom/seibel/distanthorizons/core/render/RenderParam;Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V",
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/IDhApiMetaRenderer;runRenderPassCleanup(Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiRenderParam;)V",
                    shift = At.Shift.AFTER, remap = false),
            remap = false, require = 0)
    private void camafy$cfiCopyLods(CallbackInfo ci) {
        ChunksFadeInDhLods.afterLods(CAMAFY$META_RENDERER);
    }
}
