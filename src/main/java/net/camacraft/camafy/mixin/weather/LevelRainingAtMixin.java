package net.camacraft.camafy.mixin.weather;

import net.camacraft.camafy.compat.twilightforest.TwilightClouds;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code Level.isRainingAt} answers for the local weather at its own position (see {@code WeatherHooks.isRainingAtStart}).
 * At priority 900, so it is applied, and its HEAD handler runs, before other mods' at the default 1000: Serene Seasons
 * replaces the method at HEAD (always cancelling) with vanilla's test and the season in it, which without a position
 * context reads the weather of whatever is being ticked (its issue #593 with another local-weather mod). Camafy's test
 * has the season in it too ({@code season.Seasons.precipitation}), so where the level has weather it answers first and
 * Serene Seasons' runs only where Camafy leaves vanilla to it. Its own class, so the rest of {@code LevelWeatherMixin}
 * keeps the default priority (0.1.59).
 */
@Mixin(value = Level.class, priority = 900)
public abstract class LevelRainingAtMixin {
    @Shadow
    protected float rainLevel;

    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void camafy$localRainingAt(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        int answer = WeatherHooks.isRainingAtStart((Level) (Object) this, pos, this.rainLevel);
        // a HEAD answer skips the hooks coremods put before vanilla's returns: Twilight Forest's rainy clouds are one
        if (answer >= 0) cir.setReturnValue(TwilightClouds.rainingAt(answer == 1, (Level) (Object) this, pos));
    }
}
