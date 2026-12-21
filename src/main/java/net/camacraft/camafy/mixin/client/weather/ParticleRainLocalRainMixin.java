package net.camacraft.camafy.mixin.client.weather;

import net.camacraft.camafy.client.weather.ParticleRainLocalRain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particle Rain 4.x's drops and flakes round a weather cell follow the local rain ({@link ParticleRainLocalRain}, patch
 * {@code particle_rain_local_rain}): at the end of {@code CustomParticle}'s constructor a particle that falls with the
 * weather is taken out again where the rain level of its column says so, before it is ever drawn. By name
 * ({@code @Pseudo}), plain Mixin, optional; applied only with Particle Rain 4 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "pigcart.particlerain.particle.CustomParticle", remap = false)
public abstract class ParticleRainLocalRainMixin {
    @Inject(method = "<init>", at = @At("RETURN"), require = 0, remap = false)
    private void camafy$followTheLocalRain(CallbackInfo ci) {
        ParticleRainLocalRain.spawned(this);
    }
}
