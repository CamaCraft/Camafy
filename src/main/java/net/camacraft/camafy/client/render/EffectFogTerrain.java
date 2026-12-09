package net.camacraft.camafy.client.render;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Patch {@code effect_fog_terrain} (0.1.151): under darkness and blindness the chunks past the effect's fog are drawn,
 * whole in the fog's colour, as the game itself draws them. Embeddium's fog occlusion ({@code
 * RenderSectionManager.getEffectiveRenderDistance}: the fog's end plus half a block while the fog colour is opaque)
 * stopped its section search at the effect's fog, 15 blocks under darkness and 5 under blindness, so every chunk past it
 * was left out: what lay behind showed through, where the fog's colour should be. In a large cave of the deep dark that
 * was Distant Horizons' LODs of the cave and the land round it, untextured boxes through the cave's walls, and the
 * chunks left out were not built either (Embeddium builds only what its search reaches), so when the effect ran out
 * they came back late, with holes in the walls until they were. While the camera's entity has either effect the search
 * goes out to the render distance as without it; the chunks past the fog cost what they cost on a clear day.
 */
public final class EffectFogTerrain {
    public static final String PATCH = "effect_fog_terrain";
    /** The harness's live override (null: the patch decides). */
    public static volatile Boolean harness;
    private static Boolean on;
    private static int keptFrames;

    private EffectFogTerrain() {}

    private static boolean patchOn() {
        Boolean c = on;
        if (c == null) on = c = Patches.isOn(PATCH);
        return c;
    }

    /**
     * For Embeddium's section search ({@code mixin.client.embeddium.EmbeddiumEffectFogOcclusionMixin}): whether its fog
     * occlusion stands down this frame (the camera's entity is in darkness or blind, whose fog the game draws over terrain
     * it does not leave out).
     */
    public static boolean keepTerrainPastFog() {
        Boolean h = harness;
        if (!(h != null ? h : patchOn())) return false;
        if (!(Minecraft.getInstance().getCameraEntity() instanceof LivingEntity living)) return false;
        if (!living.hasEffect(MobEffects.DARKNESS) && !living.hasEffect(MobEffects.BLINDNESS)) return false;
        keptFrames++;
        return true;
    }

    /** For the harness: how many section searches went out to the render distance under the effects. */
    public static int keptFrames() {
        return keptFrames;
    }
}
