package net.camacraft.camafy.compat.chunksfadein;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Chunks Fade In's per-LOD uniform goes only to Distant Horizons' own terrain program
 * ({@code render.chunksFadeInLodUniformsOnDhProgramOnly}, 0.1.67; mixin
 * {@code client.distanthorizons.DhMetaRendererFrameProgramMixin}; patch {@code chunksfadein_lod_uniform} since 0.1.148,
 * with any Chunks Fade In beside DH, before that only while Camafy repaired Chunks Fade In's DH support,
 * {@link ChunksFadeInDh}).
 *
 * <p>The owner, 2026-10-30, the main pack: "please figure out why my recent world in the main pack is so damn laggy. I'm
 * getting like 90 fps when I used to get like 260". Chunks Fade In 3.0.25 fades each LOD section in with a uniform of
 * its own: for every LOD buffer in both of DH's passes, from inside DH's own program's {@code render} loop, it calls
 * {@code glUniform4f} at the location of {@code cfi_chunkFadeData} in DH's program. DH draws its LODs with whatever
 * program is the frame's, and since Colorful Lighting 2.7.3 (2026-10-29) its colored-LOD program is that program
 * whenever DH is installed. That location means nothing in Colorful Lighting's program, so every LOD buffer raised an
 * OpenGL error (GL_INVALID_OPERATION, "Invalid component count"), and DH, which takes over the game's GL debug callback, parsed each one through a
 * {@code PrintStream} before ignoring it: thousands of errors a frame, a quarter of the render thread in the owner's
 * world at DH's 256-chunk LOD distance (harness {@code perf_owner}: 19% of the render thread's samples inside the
 * {@code glUniform4f}, 7% in DH's {@code GLMessageOutputStream}). Shader packs are the same case (Iris's programs).
 *
 * <p>Fix: once a frame, after DH has picked the frame's program ({@code GlDhMetaRenderer_forge.runRenderPassSetup}), the
 * location Chunks Fade In keeps in DH's own program is set to -1 while another program draws, which its
 * {@code bindUniforms} already skips, and put back when DH's own program draws again. Chunks Fade In's per-section fade
 * only ever existed in DH's own program (its shader patch), so nothing is lost. No DH or Chunks Fade In type is named
 * here: the frame's program, DH's own program and Chunks Fade In's field are found by name, once.
 *
 * <p>0.1.148: Chunks Fade In 3.0.30 (2026-12-08) supports DH 3.4 itself, so Camafy's repair stands aside for it, but
 * it sets the same uniform the same way (its {@code modifyRender} binds each LOD buffer's fader into DH's program
 * while Colorful Lighting's program draws): 196 fps against 393 with 3.0.25 and this guard, in a flat world with DH's
 * default LOD distance (harness {@code perf_owner}); with the uniform skipped live, 399. The guard therefore no longer
 * depends on the repair.
 *
 * @since 0.1.67
 */
public final class ChunksFadeInDhUniforms {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.chunksFadeInLodUniformsOnDhProgramOnly"));

    private static boolean broken;
    private static Object ownProgram;
    private static Field fadeLocation;
    /** The location Chunks Fade In found in DH's own program; -2 until read. */
    private static int realLocation = -2;
    private static boolean held;
    private static long framesHeld;
    private static long framesOwn;

    private ChunksFadeInDhUniforms() {
    }

    /**
     * Called on the render thread once a frame with DH's program for this frame (DH's own, Colorful Lighting's, a shader
     * pack's), right after DH chose it, and the name of DH's terrain renderer, which holds DH's own program.
     */
    public static void frameProgram(Object frameProgram, String dhTerrainRenderer) {
        if (broken || frameProgram == null) return;
        try {
            if (fadeLocation == null && !find(dhTerrainRenderer)) return;
            boolean hold = !FORCED_OFF && CamafyClientConfig.chunksFadeInLodUniformsOnDhProgramOnly() && frameProgram != ownProgram;
            if (realLocation == -2) realLocation = fadeLocation.getInt(ownProgram);
            if (hold != held) {
                fadeLocation.setInt(ownProgram, hold ? -1 : realLocation);
                held = hold;
            }
            if (hold) framesHeld++;
            else framesOwn++;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            Camafy.LOGGER.warn("[camafy] Chunks Fade In's LOD uniform guard stands down: {}", e.toString());
        }
    }

    private static boolean find(String dhTerrainRenderer) throws ReflectiveOperationException {
        Class<?> renderer = Class.forName(dhTerrainRenderer);
        Object instance = renderer.getField("INSTANCE").get(null);
        Method get = renderer.getMethod("getTerrainShaderProgram");
        Object program = get.invoke(instance);
        if (program == null) return false;
        // Chunks Fade In's @Unique int, merged into DH's program class (its name kept, or prefixed by Mixin on a clash)
        for (Class<?> c = program.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == int.class && f.getName().endsWith("chunkFadeData")) {
                    f.setAccessible(true);
                    ownProgram = program;
                    fadeLocation = f;
                    Camafy.LOGGER.info("[camafy] Chunks Fade In's LOD fade uniform goes only to Distant Horizons' own program"
                            + " (render.chunksFadeInLodUniformsOnDhProgramOnly; -Dcamafy.chunksFadeInLodUniformsOnDhProgramOnly=false leaves it as shipped)");
                    return true;
                }
            }
        }
        broken = true;
        Camafy.LOGGER.info("[camafy] Chunks Fade In's LOD fade uniform isn't in Distant Horizons' program here: nothing to guard");
        return false;
    }

    /** Frames another program drew while Chunks Fade In's uniform was held back (for the harness). */
    public static long framesHeld() {
        return framesHeld;
    }

    /** Frames DH's own program drew with Chunks Fade In's uniform in place (for the harness). */
    public static long framesOwn() {
        return framesOwn;
    }

    /** Whether the uniform is held back right now (for the harness). */
    public static boolean held() {
        return held;
    }
}
