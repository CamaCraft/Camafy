package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.client.weather.WeatherFog;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The fog a weather pulled in holds with Distant Horizons ({@code render.weatherFogWithDistantHorizons}). DH's own
 * mixin runs at the end of {@code setupFog} and pushes vanilla's fog start and end past 4e14 (its "vanilla fog
 * disabled"), after Forge's event had applied the weather's fog. This runs after DH's (priority 2000: a mixin
 * applied later injects its callback after the earlier one's) and, only where DH has just pushed the fog away and
 * the latest terrain fog carries a weather's, sets the weather's start and end again. Without DH, or with its
 * vanilla fog on, the fog is never that far and nothing happens.
 */
@Mixin(value = FogRenderer.class, priority = 2000)
public abstract class FogRendererDistantHorizonsMixin {
    /** Anything past this is a fog "disabled" by DH (4.2e14 and up), never a real one. */
    private static final float DISABLED = 1.0e12F;

    @Inject(method = "setupFog(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/FogRenderer$FogMode;FZF)V", at = @At("RETURN"))
    private static void camafy$weatherFogAfterDh(Camera camera, FogRenderer.FogMode mode, float renderDistance, boolean thickFog, float partialTick, CallbackInfo ci) {
        if (mode != FogRenderer.FogMode.FOG_TERRAIN || !WeatherFog.active()) return;
        if (RenderSystem.getShaderFogStart() < DISABLED && RenderSystem.getShaderFogEnd() < DISABLED) return;
        RenderSystem.setShaderFogStart(WeatherFog.near());
        RenderSystem.setShaderFogEnd(WeatherFog.far());
    }
}
