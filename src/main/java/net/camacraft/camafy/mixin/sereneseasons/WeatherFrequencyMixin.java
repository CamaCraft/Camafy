package net.camacraft.camafy.mixin.sereneseasons;

import net.camacraft.camafy.season.SeasonConfig;
import net.camacraft.camafy.weather.BackgroundMode;
import net.camacraft.camafy.weather.Weathers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Serene Seasons 9.x writes vanilla's rain and thunder countdowns every level tick by the season, and in winter sets
 * vanilla's rain and thunder off every tick (no whitelist or {@code doWeatherCycle} check). While Camafy's local weather
 * runs the weather (a background mode other than vanilla's: More Weathers), that cycle isn't vanilla's to set; More
 * Weathers weighs its own weathers by the season. Stood down unless {@code seasons.sereneSeasonsWeatherTimers}. By name,
 * applied only with Serene Seasons 9.x.
 */
@Pseudo
@Mixin(targets = "sereneseasons.season.RandomUpdateHandler", remap = false)
public abstract class WeatherFrequencyMixin {
    @Inject(method = "adjustWeatherFrequency", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$camafyWeatherRunsTheCycle(CallbackInfo ci) {
        if (!SeasonConfig.sereneSeasonsWeatherTimers() && Weathers.backgroundMode() != BackgroundMode.VANILLA) ci.cancel();
    }
}
