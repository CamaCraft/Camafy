package net.camacraft.camafy.mixin.client.weather;

import net.camacraft.camafy.client.weather.ParticleRainCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Particle Rain 4.x (pigcart, the main pack's) asks {@code VersionUtil.getPrecipitationAt} whether a particle is a rain
 * drop or a snow flake: answered with what falls there by Camafy's local weather ({@link ParticleRainCompat}). By name
 * ({@code @Pseudo}), plain Mixin, optional; applied only when that class is in the pack ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "pigcart.particlerain.VersionUtil", remap = false)
public abstract class ParticleRainPrecipitationMixin {
    @Inject(method = "getPrecipitationAt", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$localWeatherDecides(Level level, Holder<Biome> biome, BlockPos pos, CallbackInfoReturnable<Biome.Precipitation> cir) {
        Biome.Precipitation p = ParticleRainCompat.precipitationAt(level, pos);
        if (p != null) cir.setReturnValue(p);
    }
}
