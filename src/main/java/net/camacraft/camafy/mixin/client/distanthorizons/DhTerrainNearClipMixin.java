package net.camacraft.camafy.mixin.client.distanthorizons;

import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import net.camacraft.camafy.client.render.DhLodNearClip;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.3's and 3.4's terrain program: its LODs start where DH starts fading the vanilla terrain into them, not at
 * its near clip ({@link DhLodNearClip}, {@code render.distantHorizonsLodsStartAtVanillaFade}). At the end of
 * {@code fillUniformData}, which binds the program and sets its uniforms, the clip uniforms are set again. By name
 * ({@code @Pseudo}): the Forge half of DH's jar; applied only with DH 3.3 or 3.4 and not with
 * {@code -Dcamafy.dhLodsStartAtVanillaFade=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.terrain.GlDhTerrainShaderProgram_forge", remap = false)
public abstract class DhTerrainNearClipMixin {
    @Shadow(remap = false)
    public int uClipDistance;
    @Shadow(remap = false)
    public int uDitherDhRendering;

    @Inject(method = "fillUniformData(Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiRenderParam;)V",
            at = @At("TAIL"), remap = false, require = 0)
    private void camafy$lodsStartAtVanillaFade(DhApiRenderParam param, CallbackInfo ci) {
        DhLodNearClip.apply(uClipDistance, uDitherDhRendering, param.nearClipPlane);
    }
}
