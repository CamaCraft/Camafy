package net.camacraft.camafy.mixin.weather;

import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla lays a snow layer at a fixed rate wherever it is raining and the biome snows (one column in sixteen chunk
 * ticks), asking only "is it raining?", a yes or no. Under a local cell the layers now come at the rate of the snow
 * that falls there ({@link WeatherHooks#snowFallsNow}): light snow piles at two fifths of the rate of heavy, the
 * edge of a cell slower than its core, an overcast cell not at all (0.1.60, the owner: "if the intensity of snow is
 * very low, the snow piles should be slowed"). At priority 900 so it answers before Serene Seasons' own HEAD
 * injection on this method (which decides by the season); where the roll passes, the decision is left to them.
 */
@Mixin(value = Biome.class, priority = 900)
public abstract class BiomeShouldSnowMixin {
    @Inject(method = "shouldSnow", at = @At("HEAD"), cancellable = true)
    private void camafy$snowAtTheRateItFalls(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!WeatherHooks.snowFallsNow(level, pos)) cir.setReturnValue(false);
    }
}
