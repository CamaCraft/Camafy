package net.camacraft.camafy.mixin.client.streamsreflowing;

import net.camacraft.camafy.client.compat.streamsreflowing.StreamSplashes;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Streams Reflowing 2.17's splash particles end when they have fallen into a solid block ({@link StreamSplashes};
 * 0.1.113). 2.17 has no splash class of its own to hook any more, so the particle is recognised by the registered type
 * it is made from ({@code streamsreflowing:stream_splash}) when the engine makes it, and checked right after the engine
 * ticks it, before it is drawn again. Two plain {@code @Inject}s (they stack with other mods' hooks): the return of
 * {@code createParticle}, and the tail of {@code tickParticle}, which AsyncParticles' own tick loop still calls for
 * every particle. Only with Streams Reflowing 2.17.x ({@code CamafyMixinPlugin}).
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineStreamSplashMixin {

    @Inject(method = "createParticle", at = @At("RETURN"))
    private void camafy$markStreamSplash(ParticleOptions options, double x, double y, double z, double dx, double dy, double dz,
                                         CallbackInfoReturnable<Particle> cir) {
        Particle particle = cir.getReturnValue();
        if (particle != null && StreamSplashes.isSplashType(options.getType())) {
            ((StreamSplashes.Mark) particle).camafy$markStreamSplash();
        }
    }

    @Inject(method = "tickParticle", at = @At("TAIL"))
    private void camafy$endStreamSplashInSolidBlocks(Particle particle, CallbackInfo ci) {
        if (((StreamSplashes.Mark) particle).camafy$isStreamSplash()) StreamSplashes.afterTick(particle);
    }
}
