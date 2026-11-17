package net.camacraft.camafy.mixin.client.streamsreflowing;

import net.camacraft.camafy.client.compat.streamsreflowing.StreamSplashes;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * The mark a particle made from Streams Reflowing 2.17's splash type carries ({@link StreamSplashes}; 0.1.113): one
 * field, read by {@code ParticleEngineStreamSplashMixin} after each tick of a particle. Only with Streams Reflowing 2.17.x
 * ({@code CamafyMixinPlugin}).
 */
@Mixin(Particle.class)
public abstract class ParticleStreamSplashMarkMixin implements StreamSplashes.Mark {
    @Unique
    private boolean camafy$streamSplash;

    @Override
    public boolean camafy$isStreamSplash() {
        return camafy$streamSplash;
    }

    @Override
    public void camafy$markStreamSplash() {
        camafy$streamSplash = true;
    }
}
