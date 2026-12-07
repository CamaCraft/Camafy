package net.camacraft.camafy.mixin.client.embeddium;

import net.camacraft.camafy.client.weather.dh.DhWeatherFogTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code dh_weather_fog_terrain}: in a weather's fog with Distant Horizons, Embeddium's section search goes out to
 * the render distance instead of stopping at the fog's end ({@link DhWeatherFogTerrain}). Embeddium asks this only
 * when its fog occlusion is on and no shader pack is.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.RenderSectionManager", remap = false)
public abstract class EmbeddiumWeatherFogOcclusionMixin {
    @Shadow(remap = false)
    private float getRenderDistance() {
        throw new AssertionError();
    }

    @Inject(method = "getEffectiveRenderDistance()F", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$weatherFogKeepsTerrain(CallbackInfoReturnable<Float> cir) {
        if (DhWeatherFogTerrain.keepTerrainPastFog()) cir.setReturnValue(this.getRenderDistance());
    }
}
