package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.weather.BedrockFog;
import net.camacraft.camafy.client.weather.ClientWeatherHooks;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Weather drawing inside vanilla's weather pass: the types' own precipitation, and vanilla's rain
 * and snow per position when a cell is near (vanilla's single-level sheet then reads a rain level
 * of 0 and draws nothing). Rain particles and sounds likewise, from the start of {@code tickRain}
 * (which Oculus/Iris doesn't hook). The sky (sun, moon and stars fading behind rain) darkens by sky
 * darkening rather than rain.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererWeatherMixin {
    @Shadow
    private ClientLevel level;

    /**
     * Just before vanilla reads the rain level for its sheet: past the dimension's own weather renderer
     * and inside Oculus/Iris's weather phase (which it sets right after that renderer, and ends at the
     * method's return), so shader packs draw Camafy's sheets with their weather program.
     */
    @Inject(method = "renderSnowAndRain", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private void camafy$precipitation(LightTexture lightTexture, float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        ClientWeatherHooks.renderPrecipitation(lightTexture, partialTick, camX, camY, camZ);
    }

    @Inject(method = "tickRain", at = @At("HEAD"), cancellable = true)
    private void camafy$tickPrecipitation(Camera camera, CallbackInfo ci) {
        if (ClientWeatherHooks.tickPrecipitation(camera)) ci.cancel();
    }

    @Inject(method = "renderSky", at = @At("HEAD"))
    private void camafy$skyStart(PoseStack poseStack, Matrix4f projection, float partialTick, Camera camera, boolean foggy, Runnable fogSetup, CallbackInfo ci) {
        if (level != null) {
            WeatherHooks.beginDarkening(level);
            // the bedrock fog's cover of the sky dims its sun, moon and stars with it (0.1.159; 0 without the fog)
            WeatherHooks.beginSky(level, BedrockFog.skyBodiesCover());
        }
    }

    @Inject(method = "renderSky", at = @At("RETURN"))
    private void camafy$skyEnd(PoseStack poseStack, Matrix4f projection, float partialTick, Camera camera, boolean foggy, Runnable fogSetup, CallbackInfo ci) {
        if (level != null) {
            WeatherHooks.endDarkening(level);
            WeatherHooks.endSky(level);
        }
    }
}
