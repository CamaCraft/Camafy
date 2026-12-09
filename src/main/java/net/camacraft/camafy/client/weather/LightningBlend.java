package net.camacraft.camafy.client.weather;

import com.mojang.blaze3d.shaders.BlendMode;
import net.camacraft.camafy.mixin.client.weather.BlendModeAccessor;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;

/**
 * Patch {@code lightning_blend} (0.1.146): lightning is drawn additive, as the game means it, whatever shader another
 * mod drew with before it.
 *
 * <p>Applying a shader also applies the blend mode of its json ({@code ShaderInstance.apply} calls
 * {@code BlendMode.apply}), and the game skips that only while the mode is the one it applied last. Every one of the
 * game's own shaders has the same mode (blend on, source alpha over one minus source alpha), so in the game alone the
 * render type's own blend always stands. But {@code BlendMode} records the last mode only when the blend is switched on
 * or off: after a mod's shader without a blend mode (VS Genesis' planets, drawn in the sky every frame; Wakes, The
 * Sift, Clockwork, Zero Point Systems), the next shader of the game turns the blend back on with source alpha over one
 * minus source alpha, over whatever its render type had just set. When that next draw was a lightning bolt
 * ({@code RenderType.lightning()}: additive, source alpha over one), the bolt was blended as a see-through grey
 * (0.45, 0.45, 0.5 at 0.3 a layer) and drawn darker than the day sky behind it; it happened only in frames where such a
 * shader ran last before the bolt. Here, just before the lightning shader is applied, the record is set to its own mode,
 * so applying it changes nothing and the render type's additive blend stands. The bolts, the dragon's death rays and
 * any mod's lightning drawn through the game's lightning render type are covered; under an Oculus shader pack it stands
 * down. Render thread; one comparison per shader applied.
 */
public final class LightningBlend {
    private static long applied, kept;

    private LightningBlend() {}

    /** {@code ShaderInstance.apply}'s head, before the shader's {@code blend} is applied. */
    public static void beforeApply(ShaderInstance shader, BlendMode blend) {
        if (shader != GameRenderer.getRendertypeLightningShader() || shader == null) return;
        // under a shader pack Oculus draws the bolts with its own programs and blend handling
        if (ShaderPacks.inUse()) return;
        applied++;
        if (blend.equals(BlendModeAccessor.camafy$lastApplied())) return;
        kept++;
        BlendModeAccessor.camafy$setLastApplied(blend);
    }

    /** For the harness: "applied a kept k", how often the lightning shader was applied and how often its blend would have been overridden. */
    public static String describe() {
        return "applied " + applied + " kept " + kept;
    }

    /** For the harness. */
    public static void resetCounts() {
        applied = 0L;
        kept = 0L;
    }
}
