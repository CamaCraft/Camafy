package net.camacraft.camafy.mixin.client.streamsreflowing;

import net.camacraft.camafy.client.compat.streamsreflowing.StreamSplashes;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Streams Reflowing's splash particle ends when it has fallen into a solid block ({@link StreamSplashes}; 0.1.75). The
 * particle has gravity and no collision, so it sinks into the ground or the riverbed and is lit black there. Plain Mixin,
 * by name ({@code @Pseudo}: nothing here needs Streams Reflowing to compile), at the tail of the particle's own tick
 * ({@code tick}, SRG {@code m_5989_}; either name, none required), which it overrides itself. Streams Reflowing 2.14;
 * 2.17 has no such class ({@code ParticleEngineStreamSplashMixin} serves it).
 */
@Pseudo
@Mixin(targets = "dev.streamsreflowing.forge.particle.StreamSplashParticle", remap = false)
public abstract class StreamSplashParticleMixin {

    @Inject(method = {"m_5989_()V", "tick()V"}, at = @At("TAIL"), remap = false, require = 0)
    private void camafy$endInSolidBlocks(CallbackInfo ci) {
        StreamSplashes.afterTick((Particle) (Object) this);
    }
}
