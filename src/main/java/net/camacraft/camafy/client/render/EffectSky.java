package net.camacraft.camafy.client.render;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Camera;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Patch {@code effect_sky_hidden} (0.1.159): under darkness and blindness no sky is drawn, a dimension's own sky renderer
 * included. The game asks whether a mob effect hides the sky ({@code LevelRenderer.doesMobEffectBlockSky}) only after
 * Forge has offered the sky to the dimension's renderer ({@code DimensionSpecialEffects.renderSky}), and VS Genesis'
 * planets draw theirs there without asking: the day sky, the planet's ground below the horizon and the cloud layer on it
 * stayed bright behind a darkness fog that had turned everything else black, and they showed in front of near blocks (by
 * a path not pinned down; Chunks Fade In is not it, the same without it): as a warden's darkness came on a closed room's
 * ceiling showed clouds, its walls below eye level a sunlit plain and a pillar went half see-through, and the foot of the
 * walls past the fog's start stayed green at every light step of the effect's pulse. While the camera's entity is blind
 * or in darkness the sky pass now only sets the sky's fog and draws nothing, as the game does for its own skies; the
 * frame keeps the fog's colour behind everything.
 */
public final class EffectSky {
    public static final String PATCH = "effect_sky_hidden";
    /** The harness's live override (null: the patch decides). */
    public static volatile Boolean harness;
    private static Boolean on;
    private static int hiddenFrames;

    private EffectSky() {}

    private static boolean patchOn() {
        Boolean c = on;
        if (c == null) on = c = Patches.isOn(PATCH);
        return c;
    }

    /**
     * For the head of {@code LevelRenderer.renderSky} ({@code mixin.client.LevelRendererEffectSkyMixin}): whether the sky
     * pass draws nothing this frame, by the game's own test (the camera's entity has blindness or darkness).
     */
    public static boolean hidesSky(Camera camera) {
        Boolean h = harness;
        if (h != null ? !h : !patchOn()) return false;
        if (camera == null || !(camera.getEntity() instanceof LivingEntity living)) return false;
        if (!living.hasEffect(MobEffects.BLINDNESS) && !living.hasEffect(MobEffects.DARKNESS)) return false;
        hiddenFrames++;
        return true;
    }

    /** For the harness: how many sky passes were left out. */
    public static int hiddenFrames() {
        return hiddenFrames;
    }
}
