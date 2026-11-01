package net.camacraft.camafy.compat.chunksfadein;

import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shader-source fixes for Chunks Fade In 3.0.25's Distant Horizons support on DH 3.3 ({@link ChunksFadeInDh}), applied by
 * {@code mixin.client.chunksfadein.ShaderInjectorDhSsaoMixin} to everything Chunks Fade In's shader injector returns:
 * <ul>
 *   <li>Its SSAO patches ({@code ssao/gl/ao.frag} and {@code ssao/gl/apply.frag}) sample its fade texture at DH 3.2's
 *       screen-quad input {@code TexCoord}; DH 3.3's shaders call it {@code texCoord}, and the patched shaders don't
 *       compile ("undefined variable TexCoord"). Changed only where the source holds Chunks Fade In's sample at
 *       {@code TexCoord} and declares {@code in vec2 texCoord;} without a {@code TexCoord} of its own.</li>
 *   <li>Its patch of DH's terrain fragment shader ({@code terrain/gl/frag.frag}) takes DH's near clip out: DH's plain
 *       clip {@code viewDist < uClipDistance && uClipDistance > 0.0} becomes {@code false}, and DH's dithered fade
 *       ({@code ditherDhFade}, on by default) runs only where Chunks Fade In's LOD mask marks the vanilla section there
 *       drawn and faded in ({@code bool allowDither = !uDitherDhRendering;}, set true inside the mask). Wherever the mask
 *       is empty, DH's LODs were drawn at any distance, under the vanilla terrain too, and since DH draws them before the
 *       vanilla terrain, which covers them only where it draws something, an LOD cell (always a whole block) showed
 *       through the air of every non-full block as the block's full cube from a few blocks off: a moss carpet, a slab,
 *       iron bars (the owner, 2026-10-29, the main pack). Measured (harness {@code dh_nonfull}, the main pack, the row in
 *       chunks DH took in, DH's own program): over half of a moss carpet's cell and a third of iron bars' covered by the
 *       LOD from 10 blocks out, the mask never marking it. DH's near clip is put back ({@link #keepsDhClip}): the plain
 *       clip where Chunks Fade In's mask is empty, its mask's dither where it isn't; its LOD faders and the vanilla chunks'
 *       fade from the LODs behind them (beyond the clip, where chunks load) are as before.
 *       {@code -Dcamafy.chunksFadeInKeepsDhClip=false} leaves its terrain patch as it is.</li>
 *   <li>0.1.67: in that clip, translucent LODs (water, ice, glass) keep DH's own dithered start, from a third less than the
 *       clip to the clip ({@link #translucentLodsKeepDhFade}): clipped outright at DH's vanilla-fade start like the opaque
 *       ones, the LOD sea took over the vanilla sea floor at once there, a sharp ring on deep water (the owner, 2026-10-30).
 *       {@code -Dcamafy.chunksFadeInTranslucentLodsKeepDhFade=false} clips them with the rest.</li>
 * </ul>
 */
public final class ChunksFadeInDhShaders {
    private ChunksFadeInDhShaders() {
    }

    private static final String CFI_SAMPLE_DH32 = "cfi_fadeTex, TexCoord)";
    private static final String CFI_SAMPLE_DH33 = "cfi_fadeTex, texCoord)";
    /** What Chunks Fade In leaves of DH's plain near clip, and the clip. */
    private static final String CFI_CLIP_OFF = "if (false)";
    private static final String DH_CLIP = "if (viewDist < uClipDistance && uClipDistance > 0.0)";
    private static final AtomicInteger FIXED = new AtomicInteger();
    private static final AtomicInteger CLIPS_KEPT = new AtomicInteger();
    /**
     * DH's plain clip with translucent LODs (water, ice, glass) let through as DH's own dither lets them in, from a third
     * less than the clip (with Camafy's clip at DH's vanilla-fade start, (near clip + 16) x 1.5, that is DH's own clip,
     * near clip + 16) to the clip (0.1.67).
     */
    private static final String DH_CLIP_TRANSLUCENT_DITHERED = "if (viewDist < uClipDistance && uClipDistance > 0.0"
            + " && !(fragColor.a < 0.999 && smoothstep(uClipDistance / 1.5, uClipDistance, viewDist) > bayerMatrix4x4(gl_FragCoord.xy) + 0.001))";
    private static final AtomicInteger TRANSLUCENT_KEPT = new AtomicInteger();

    /**
     * Whether translucent LODs keep DH's own dithered start in Chunks Fade In's terrain patch (on unless
     * {@code -Dcamafy.chunksFadeInTranslucentLodsKeepDhFade=false}; read when the shader is built).
     */
    public static boolean translucentLodsKeepDhFade() {
        return !"false".equalsIgnoreCase(System.getProperty("camafy.chunksFadeInTranslucentLodsKeepDhFade"));
    }

    /** How many terrain sources got the translucent LODs' dithered start (the harness reads it). */
    public static int translucentKept() {
        return TRANSLUCENT_KEPT.get();
    }

    /** How many shader sources this has fixed since the game started (the harness reads it). */
    public static int fixedSources() {
        return FIXED.get();
    }

    /** How many terrain sources got DH's near clip back since the game started (the harness reads it). */
    public static int clipsKept() {
        return CLIPS_KEPT.get();
    }

    /** Whether DH's near clip is put back into Chunks Fade In's terrain patch (on unless {@code -Dcamafy.chunksFadeInKeepsDhClip=false}). */
    public static boolean keepsDhClip() {
        return !"false".equalsIgnoreCase(System.getProperty("camafy.chunksFadeInKeepsDhClip"));
    }

    public static String fix(String source) {
        if (source == null) return null;
        return fixSsaoInput(fixTerrainClip(source));
    }

    /**
     * DH's near clip back in Chunks Fade In's patch of DH's terrain fragment shader, recognised by its LOD mask sampler and
     * DH's clip uniform: the plain clip where it left {@code false}, and outside its mask that clip rather than nothing.
     * Each part changed only where it occurs exactly once.
     */
    private static String fixTerrainClip(String source) {
        if (!keepsDhClip() || !source.contains("cfi_lodMask") || !source.contains("uClipDistance")) return source;
        String out = source;
        // only the plain clip: Chunks Fade In's dither gate (allowDither = !uDitherDhRendering) stays, because it is the one
        // use of uDitherDhRendering left, and DH 3.3 throws "Uniform name not found" on every frame for a uniform the
        // compiler dropped (a first build that replaced the gate did that). With DH's dither on (the default) everything
        // outside the mask then takes the plain clip; with it off, Chunks Fade In dithers everywhere, as it did.
        if (count(out, CFI_CLIP_OFF) == 1) out = out.replace(CFI_CLIP_OFF, DH_CLIP);
        // 0.1.67: translucent LODs (the sea's surface) keep DH's own dithered start; clipped outright at the vanilla fade
        // like the opaque ones, the LOD sea took over the vanilla sea floor at once there (DH's vanilla fade counts that
        // floor as far away): a sharp ring on deep water (the owner, 2026-10-30)
        if (translucentLodsKeepDhFade() && count(out, DH_CLIP) == 1 && out.contains("bayerMatrix4x4(") && out.contains("fragColor")) {
            out = out.replace(DH_CLIP, DH_CLIP_TRANSLUCENT_DITHERED);
            if (TRANSLUCENT_KEPT.getAndIncrement() == 0) {
                LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In: translucent LODs keep Distant Horizons' dithered start"
                        + " (-Dcamafy.chunksFadeInTranslucentLodsKeepDhFade=false clips them with the rest)");
            }
        }
        if (out.equals(source)) return source;
        if (CLIPS_KEPT.getAndIncrement() == 0) {
            LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In: Distant Horizons' near clip kept in its LOD terrain patch"
                    + " (-Dcamafy.chunksFadeInKeepsDhClip=false leaves it out)");
        }
        return out;
    }

    private static int count(String source, String part) {
        int n = 0;
        for (int i = source.indexOf(part); i >= 0; i = source.indexOf(part, i + part.length())) n++;
        return n;
    }

    private static String fixSsaoInput(String source) {
        if (!source.contains(CFI_SAMPLE_DH32)) return source;
        if (!source.contains("in vec2 texCoord;") || source.contains("in vec2 TexCoord;")) return source;
        if (FIXED.getAndIncrement() == 0) {
            LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In: its SSAO shader patch now samples DH 3.3's texCoord");
        }
        return source.replace(CFI_SAMPLE_DH32, CFI_SAMPLE_DH33);
    }
}
