package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The fog colour darkens by the local weather's sky darkening, as the sky does. */
@Mixin(FogRenderer.class)
public abstract class FogRendererWeatherMixin {
    @Inject(method = "setupColor", at = @At("HEAD"))
    private static void camafy$fogColorStart(Camera camera, float partialTick, ClientLevel level, int renderDistance, float bossColorModifier, CallbackInfo ci) {
        WeatherHooks.beginDarkening(level);
    }

    @Inject(method = "setupColor", at = @At("RETURN"))
    private static void camafy$fogColorEnd(Camera camera, float partialTick, ClientLevel level, int renderDistance, float bossColorModifier, CallbackInfo ci) {
        WeatherHooks.endDarkening(level);
    }
}
