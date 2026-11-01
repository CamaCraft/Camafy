package net.camacraft.camafy.mixin.client.weather;

import net.camacraft.camafy.client.weather.ParticleRainCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Pretty Rain 1.1.x (uhhh clean's particle weather) asks the biome directly ({@code Biome.getPrecipitationAt}) in its
 * particle spawner and its rain sound: answered with what falls there by Camafy's local weather
 * ({@link ParticleRainCompat}), the biome's answer where the level has none. A redirect of Pretty Rain's own call sites
 * (no other mod touches them), by name ({@code @Pseudo}), above the default priority and optional; applied only when
 * that class is in the pack ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.leclowndu93150.particlerain.WeatherParticleSpawner", remap = false, priority = 1100)
public abstract class PrettyRainPrecipitationMixin {
    @Redirect(method = {"spawnParticle", "getBiomeSound"}, remap = false, require = 0,
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private static Biome.Precipitation camafy$localWeatherDecides(Biome biome, BlockPos pos) {
        Biome.Precipitation p = ParticleRainCompat.precipitationAt(Minecraft.getInstance().level, pos);
        return p != null ? p : biome.getPrecipitationAt(pos);
    }
}
