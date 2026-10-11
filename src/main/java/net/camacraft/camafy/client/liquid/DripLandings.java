package net.camacraft.camafy.client.liquid;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A coat's drip lands in the drip's own colour. The drips ({@link CoatDrips}) are vanilla's falling-water particle
 * tinted to the liquid, and vanilla lands that particle as its untinted water splash: a gasoline or honey drip hit the
 * ground in water's blue (the owner's report, 2026-10-10). A drip marked here lands as a small landing drop (vanilla's
 * honey/lava landing particle, whose texture is white) in the falling drip's colour, short-lived like a splash for a
 * thin liquid and lingering like honey's for a thick one ({@code mixin.client.DripLandColourMixin}).
 *
 * <p>Particles may tick off the render thread (AsyncParticles), so the marks are a synchronised weak map.
 */
public final class DripLandings {
    private static final Map<Particle, Boolean> MARKED = Collections.synchronizedMap(new WeakHashMap<>());

    private DripLandings() {}

    /** This drip lands in its own colour; {@code thick}: a thick liquid's landing lingers (honey's), a thin one's is a splash's moment. */
    public static void mark(Particle drip, boolean thick) {
        MARKED.put(drip, thick);
    }

    /** Whether the drip was marked, and forgets it. Null: not one of ours. */
    public static Boolean take(Particle drip) {
        return MARKED.remove(drip);
    }

    /** The landing drop for a marked drip that touched the ground at x, y, z, in the drip's colour. */
    public static void land(boolean thick, double x, double y, double z, float r, float g, float b) {
        Particle land = Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.LANDING_HONEY, x, y, z, 0.0, 0.0, 0.0);
        if (land == null) return;
        land.setColor(r, g, b);
        if (!thick) land.setLifetime(5 + (int) (Math.random() * 5.0));
    }
}
