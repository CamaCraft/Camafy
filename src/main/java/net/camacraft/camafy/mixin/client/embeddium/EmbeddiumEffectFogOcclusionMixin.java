package net.camacraft.camafy.mixin.client.embeddium;

import net.camacraft.camafy.client.render.EffectFogTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code effect_fog_terrain}: under darkness and blindness Embeddium's section search goes out to the render
 * distance instead of stopping at the effect's fog ({@link EffectFogTerrain}). Embeddium asks this only when its fog
 * occlusion is on and no shader pack is.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.RenderSectionManager", remap = false)
public abstract class EmbeddiumEffectFogOcclusionMixin {
    @Shadow(remap = false)
    private float getRenderDistance() {
        throw new AssertionError();
    }

    @Inject(method = "getEffectiveRenderDistance()F", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$effectFogKeepsTerrain(CallbackInfoReturnable<Float> cir) {
        if (EffectFogTerrain.keepTerrainPastFog()) cir.setReturnValue(this.getRenderDistance());
    }
}
