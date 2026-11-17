package net.camacraft.camafy.client.compat.streamsreflowing;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Streams Reflowing's splash particles end when they enter a solid block (0.1.75; switch
 * {@code compat.streamsSplashesEndInSolidBlocks}, patch {@code stream_splashes}).
 * The splash is the one Streams particle with gravity and no collision, so after a dozen ticks it has fallen into the
 * ground or the riverbed, and a particle inside an opaque block is lit black (vanilla and Colorful Lighting alike,
 * harness {@code cascade_black}: the black ones sat at y -60.05 inside the grass, where the light sample is 0). Particular
 * guards its own cascade particles the same way. Nothing of Streams Reflowing is copied or named but its registered
 * particle type.
 *
 * <p>Two ways in: Streams 2.14 has a splash particle class of its own, and the mixin
 * {@code mixin.client.streamsreflowing.StreamSplashParticleMixin} calls {@link #afterTick} at the end of its tick.
 * 2.17 (0.1.113) no longer has that class, so a particle made from the registered type {@code streamsreflowing:stream_splash}
 * is marked when the game's particle engine makes it ({@code ParticleEngineStreamSplashMixin}, the mark itself
 * {@code ParticleStreamSplashMarkMixin}) and checked after the engine ticks it, for 2.17.x only ({@code CamafyMixinPlugin}).
 */
public final class StreamSplashes {
    /** Streams Reflowing's registered splash particle type. */
    public static final ResourceLocation SPLASH_TYPE = new ResourceLocation("streamsreflowing", "stream_splash");

    private static int removed;
    private static volatile ParticleType<?> splashType;
    private static volatile boolean splashTypeLooked;

    private StreamSplashes() {
    }

    /** A particle that may carry the splash mark (every particle, through {@code ParticleStreamSplashMarkMixin}). */
    public interface Mark {
        boolean camafy$isStreamSplash();

        void camafy$markStreamSplash();
    }

    /** Whether {@code type} is Streams Reflowing's splash (resolved once, the first time a particle is made). */
    public static boolean isSplashType(ParticleType<?> type) {
        if (!splashTypeLooked) {
            splashType = ForgeRegistries.PARTICLE_TYPES.getValue(SPLASH_TYPE);
            splashTypeLooked = true;
        }
        return type != null && type == splashType;
    }

    /** Called at the end of a splash particle's tick: removes it when its position is inside a block that renders solid. */
    public static void afterTick(Particle particle) {
        if (!CamafyClientConfig.streamsSplashesEndInSolidBlocks() || !particle.isAlive()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        AABB box = particle.getBoundingBox();
        BlockPos pos = BlockPos.containing((box.minX + box.maxX) * 0.5, box.minY, (box.minZ + box.maxZ) * 0.5);
        if (!level.hasChunkAt(pos)) return;
        if (level.getBlockState(pos).isSolidRender(level, pos)) {
            particle.remove();
            removed++;
        }
    }

    /** How many splashes were ended inside a solid block this session (for the harness). */
    public static int removed() {
        return removed;
    }
}
