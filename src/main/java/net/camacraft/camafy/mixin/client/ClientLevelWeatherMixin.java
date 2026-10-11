package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.weather.ClientWeatherHooks;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The sky colour, the lightmap's sky brightness and the cloud colour darken by the local weather's
 * sky darkening (not its rain: rain on a sunny day keeps a blue sky), then pass through the weather
 * renderers' sky, brightness and cloud hooks. While the clouds are shaded per cell (storm clouds), their
 * colour is the background weather's alone.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelWeatherMixin {
    @Inject(method = "getSkyColor", at = @At("HEAD"))
    private void camafy$skyColorStart(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        WeatherHooks.beginDarkening((ClientLevel) (Object) this);
    }

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void camafy$skyColor(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        ClientLevel level = (ClientLevel) (Object) this;
        WeatherHooks.endDarkening(level);
        cir.setReturnValue(ClientWeatherHooks.skyColor(level, cir.getReturnValue(), partialTick));
    }

    @Inject(method = "getSkyDarken", at = @At("HEAD"))
    private void camafy$skyDarkenStart(float partialTick, CallbackInfoReturnable<Float> cir) {
        WeatherHooks.beginDarkening((ClientLevel) (Object) this);
    }

    @Inject(method = "getSkyDarken", at = @At("RETURN"), cancellable = true)
    private void camafy$skyDarken(float partialTick, CallbackInfoReturnable<Float> cir) {
        ClientLevel level = (ClientLevel) (Object) this;
        WeatherHooks.endDarkening(level);
        cir.setReturnValue(ClientWeatherHooks.skyBrightness(level, cir.getReturnValue(), partialTick));
    }

    @Inject(method = "getCloudColor", at = @At("HEAD"))
    private void camafy$cloudColorStart(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        ClientWeatherHooks.cloudColorStart((ClientLevel) (Object) this);
    }

    @Inject(method = "getCloudColor", at = @At("RETURN"), cancellable = true)
    private void camafy$cloudColor(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        cir.setReturnValue(ClientWeatherHooks.cloudColorEnd((ClientLevel) (Object) this, cir.getReturnValue(), partialTick));
    }
}
