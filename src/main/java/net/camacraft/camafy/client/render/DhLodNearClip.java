package net.camacraft.camafy.client.render;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FogType;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.util.HashMap;
import java.util.Map;

/**
 * Distant Horizons' LODs start where DH starts fading the vanilla terrain into them, not at DH's near clip
 * ({@code render.distantHorizonsLodsStartAtVanillaFade}; mixin {@code client.distanthorizons.DhTerrainNearClipMixin},
 * DH 3.3 and 3.4). Holds no DH type: the mixin hands over the uniform locations and the frame's near clip.
 *
 * <p>DH draws its LODs before the vanilla terrain, which covers them only where it draws something, and keeps them out
 * of the vanilla area only inside its near clip ({@code uClipDistance}: {@code RenderUtil.getNearClipPlaneInBlocks()}
 * + 16, dithered out to 1.5 times that). That near clip is the overdraw distance (0.8 of the render distance at 8 chunks)
 * divided by the frustum's corner factor ({@code sqrt(1 + tan(35)^2 (aspect^2 + 1))}: 1.74 on a 16:9 window, 2.07 on the
 * owner's 21:9 one), a near-plane distance that DH's shader compares with the radial distance: on the owner's window LODs
 * were dithered in from 65 blocks and whole from 98, inside the 128-block render distance. An LOD cell is always a whole
 * block, so through the air of every non-full block out there the LOD's cube showed: a moss carpet, a slab, iron bars
 * faded into full blocks a little way off (the owner, 2026-10-29). DH starts blending the vanilla terrain into its LODs
 * at (near clip + 16) x 1.5 (its {@code GlDhVanillaFadeShader}); LODs before that point only ever show through gaps.
 * Here the LODs are clipped, not dithered, at that point: DH's own program gets {@code uClipDistance} = the fade start and
 * {@code uDitherDhRendering} off (its plain clip). In Chunks Fade In's patch of DH's program (recognised by its
 * {@code cfi_lodMask} uniform; Camafy's {@code compat.chunksfadein.ChunksFadeInDhShaders} gives it DH's plain clip back
 * outside its LOD mask) only the distance moves: its mask's dither and the plain clip both start at the fade start. Colorful Lighting's own LOD program does the same by itself (its {@code
 * dhLodsStartAtVanillaFade}). DH's debug "LOD only" mode is left alone.
 *
 * <p>Since 0.1.64 the same hook draws no LOD at all while DH's fog state is "special" ({@code render.distantHorizonsLodsHiddenInFluids}):
 * the camera in water, lava or powder snow, at a block holding a modded fluid, or blind (DH 3.3's
 * {@code MinecraftRenderWrapper.isFogStateSpecial}, mirrored in {@link #hiddenNow}). DH then sets its far fog to start at
 * 0 and be whole everywhere ({@code FogRenderParamFactory}), so every LOD is drawn in the fog colour; vanilla's own fog ends
 * well inside the LODs' start (96 blocks under water at most against 98 at 8 chunks), so vanilla would show nothing of
 * that land, but the sky behind it is not the fog colour (in the owner's pack the sky is drawn without the water's fog),
 * and the LODs stood out against it as pale shapes of the far shore (the owner, 2026-10-30: "I can see distant horizon LODs
 * through water when I go underwater. They appear transparent"). The clip is set past any LOD ({@link #HIDDEN_CLIP}), so DH
 * draws nothing, its fog, far fade and vanilla fade find no LOD pixel, and its depth is empty (Backported Clouds' DH depth
 * pass then hides nothing). Colorful Lighting's own LOD program does the same by itself ({@code dhLodsHiddenInFluids}).
 */
public final class DhLodNearClip {
    private DhLodNearClip() {
    }

    /** Program id -> whether it is Chunks Fade In's patched program (asked once per program). */
    private static final Map<Integer, Boolean> CFI_PATCHED = new HashMap<>();
    private static volatile int applied;
    private static volatile int hidden;
    /** A clip past any LOD: every fragment of DH's terrain program is discarded. */
    public static final float HIDDEN_CLIP = 1.0e9f;
    /** The harness's live override of {@code render.distantHorizonsLodsHiddenInFluids} (null: the config). */
    public static volatile Boolean hideOverride;
    private static final boolean HIDE_FORCED_OFF = "false".equals(System.getProperty("camafy.dhLodsHiddenInFluids"));
    /** The harness's way to draw no LOD at all with Distant Horizons running as before (its fog, its vanilla fade): set live (0.1.134). */
    public static volatile boolean hideAllForHarness;

    /** How many frames' LOD clips this has moved (the harness reads it). */
    public static int applied() {
        return applied;
    }

    /** How many LOD passes this has drawn empty because the camera was in a fluid or blind (the harness reads it). */
    public static int hidden() {
        return hidden;
    }

    /**
     * Whether no LOD should be drawn now: the switch is on and DH's fog state is special, exactly as DH 3.3.3 decides it
     * ({@code isFogStateSpecial}): the camera's fog type isn't NONE, or the fluid at the camera's block isn't water, lava or
     * empty (a modded fluid; DH compares the registry ids, so flowing water counts too), or the player is blind or in darkness.
     */
    public static boolean hiddenNow() {
        Boolean o = hideOverride;
        if (HIDE_FORCED_OFF || !(o != null ? o : CamafyClientConfig.distantHorizonsLodsHiddenInFluids())) return false;
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera.getFluidInCamera() != FogType.NONE) return true;
        if (mc.level != null) {
            FluidState fluid = mc.level.getFluidState(camera.getBlockPosition());
            if (fluid.getType() != Fluids.WATER && fluid.getType() != Fluids.LAVA && fluid.getType() != Fluids.EMPTY) return true;
        }
        var player = mc.player;
        return player != null && (player.getEffect(MobEffects.BLINDNESS) != null || player.getEffect(MobEffects.DARKNESS) != null);
    }

    /**
     * The fade start for a near clip as DH's vanilla fade computes it, kept a chunk inside the vanilla render distance
     * (with DH's overdraw prevention set high on a narrow window it can lie past it, which would leave a ring of nothing).
     */
    public static float fadeStart(float nearClipBlocks) {
        float start = (nearClipBlocks + 16f) * 1.5f;
        var options = net.minecraft.client.Minecraft.getInstance().options;
        return options == null ? start : Math.min(start, (options.getEffectiveRenderDistance() - 1) * 16f);
    }

    /**
     * Called at the end of DH's {@code fillUniformData}, its terrain program bound: moves the clip to the fade start.
     *
     * @param clipLocation   {@code uClipDistance}'s location
     * @param ditherLocation {@code uDitherDhRendering}'s location
     * @param nearClipBlocks the frame's {@code DhApiRenderParam.nearClipPlane} (DH's {@code getNearClipPlaneInBlocks()})
     */
    public static void apply(int clipLocation, int ditherLocation, float nearClipBlocks) {
        if (clipLocation < 0) return;
        boolean hide = hiddenNow() || hideAllForHarness;
        boolean atFade = CamafyClientConfig.distantHorizonsLodsStartAtVanillaFade()
                && !"false".equals(System.getProperty("camafy.dhLodsStartAtVanillaFade"));
        if (!hide && !atFade) return;
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        if (program <= 0) return;
        // DH's debug "LOD only" mode sets the clip without its 16 blocks: left as DH set it
        if (GL20.glGetUniformf(program, clipLocation) < nearClipBlocks + 8f) return;
        boolean cfi = CFI_PATCHED.computeIfAbsent(program, p -> GL20.glGetUniformLocation(p, "cfi_lodMask") >= 0);
        GL20.glUniform1f(clipLocation, hide ? HIDDEN_CLIP : fadeStart(nearClipBlocks));
        if (!cfi && ditherLocation >= 0) GL20.glUniform1i(ditherLocation, 0);
        if (hide) hidden++;
        else applied++;
    }
}
