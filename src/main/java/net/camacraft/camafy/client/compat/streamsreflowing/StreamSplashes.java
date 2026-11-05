package net.camacraft.camafy.client.compat.streamsreflowing;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/**
 * Streams Reflowing's splash particles end when they enter a solid block (0.1.75; mixin
 * {@code mixin.client.streamsreflowing.StreamSplashParticleMixin}, switch {@code compat.streamsSplashesEndInSolidBlocks}).
 * The splash is the one Streams particle with gravity and no collision, so after a dozen ticks it has fallen into the
 * ground or the riverbed, and a particle inside an opaque block is lit black (vanilla and Colorful Lighting alike,
 * harness {@code cascade_black}: the black ones sat at y -60.05 inside the grass, where the light sample is 0). Particular
 * guards its own cascade particles the same way. Nothing of Streams Reflowing is copied: the mixin only calls this at the
 * end of the particle's own tick.
 */
public final class StreamSplashes {
    private static int removed;

    private StreamSplashes() {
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
