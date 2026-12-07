package net.camacraft.camafy.compat.chunksfadein;

import net.camacraft.camafy.Camafy;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Chunks Fade In 3.0.25's LOD-side work on Distant Horizons 3.4 ({@link ChunksFadeInDh}, 0.1.145), done by Camafy where
 * DH 3.4 took away what Chunks Fade In's own mixins hook. Called from the mixins in
 * {@code mixin.client.distanthorizons.chunksfadein} (applied only while {@link ChunksFadeInDh#dh34()}), it does what
 * Chunks Fade In's {@code IrisLodRendererMixin} / {@code NoIrisLodRendererMixin}, {@code IrisLodBufferContainerMixin} /
 * {@code NoIrisLodBufferContainerMixin} and {@code SSAOShaderMixin_forge} / {@code SSAOApplyShaderMixin_forge} did on DH
 * 3.2 and 3.3 (adapted from them; Chunks Fade In is GPL-3.0, kerudion / koteinik, as Camafy is), and
 * {@link ChunksFadeInDhCanceller} leaves those six out:
 * <ul>
 *   <li>each LOD section keeps Chunks Fade In's fader ({@code DHState.getFader}, made with the section), and before DH
 *       draws its buffers in a pass the fader moves on and its fade goes to the LOD program
 *       ({@code DhRenderProgramExt.bindUniforms}: DH's own program, or a shader pack's three LOD programs);</li>
 *   <li>before DH's first opaque pass Chunks Fade In's fade target is attached where DH's terrain shader writes it (with
 *       DH's SSAO on), and after DH's pass ends DH's picture is copied into Chunks Fade In's {@code SkyFBO}, so vanilla
 *       chunks fade in from the LODs behind them rather than from the sky;</li>
 *   <li>DH's SSAO passes get Chunks Fade In's fade texture and DH's colour texture on its units, and the SSAO apply pass
 *       blends by the fade.</li>
 * </ul>
 * Chunks Fade In's own classes are reached by name (Camafy doesn't compile against it); its switches
 * ({@code Config.isModEnabled}, {@code isFadeEnabled}, {@code CompatibilityHook}) are asked as it asks them. Anything
 * that fails stops this part for the session with one warning, and DH and Chunks Fade In run on without it.
 */
public final class ChunksFadeInDhLods {
    private static final String CFI = "com.koteinik.chunksfadein.";
    /** Chunks Fade In's texture units: its fade texture, and DH's colour texture for its SSAO patch. */
    private static final int FADE_UNIT = 13, DH_COLOR_UNIT = 3;
    /** {@code GL_COLOR_ATTACHMENT1}: where DH's terrain shader writes Chunks Fade In's fade, with SSAO on. */
    private static final int FADE_ATTACHMENT = 0x8CE1;
    private static final AtomicBoolean BROKEN = new AtomicBoolean();

    /** The pass DH's terrain program is drawing, on the render thread: its program, the camera's chunk, the render distance. */
    private static Thread passThread;
    private static Object passProgram;
    private static Object[] passIrisPrograms;
    private static int camChunkX, camChunkZ, renderDistance;

    private static MethodHandle chunkWidth;
    private static Method activeColorTexture;
    private static Object metaRenderer;
    private static int ssaoProgram = -1, ssaoFadeLoc = -1, ssaoColorLoc = -1, applyProgram = -1, applyFadeLoc = -1;

    private static long sections, binds, blits, ssaoPasses;
    private static boolean reported;

    private ChunksFadeInDhLods() {
    }

    /** Chunks Fade In's classes, resolved once on first use; {@link #OK} false when any is missing. */
    private static final class Cfi {
        static final boolean OK;
        static final MethodHandle MOD_ENABLED, FADE_ENABLED, DH_SSAO, DH_RENDERING, IRIS_PACK;
        static final MethodHandle CAMERA, RENDER_DISTANCE, TARGET_WIDTH, TARGET_HEIGHT;
        static final MethodHandle GET_FADER, DELTA, OFFSET, COEFF, RENDERED, BIND_UNIFORMS;
        static final MethodHandle SKY_INSTANCE, SKY_BIND, SKY_BIND_ATTACHMENT, SKY_TEXTURE, SKY_BLIT_TEXTURE, SKY_BLIT_FRAMEBUFFER;
        static final Class<?> PROGRAM_EXT;

        static {
            MethodHandle[] h = new MethodHandle[21];
            Class<?> ext = null;
            boolean ok = false;
            try {
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                Class<?> config = cls("config.Config"), hook = cls("hooks.CompatibilityHook"), utils = cls("core.Utils");
                Class<?> state = cls("compat.dh.DHState"), fader = cls("core.Fader"), sky = cls("core.SkyFBO");
                ext = cls("compat.dh.ext.DhRenderProgramExt");
                MethodType bool = MethodType.methodType(boolean.class), integer = MethodType.methodType(int.class);
                MethodType unitArg = MethodType.methodType(void.class, int.class);
                MethodType blit = MethodType.methodType(void.class, int.class, int.class, int.class, boolean.class);
                MethodType blitAs = MethodType.methodType(void.class, Object.class, int.class, int.class, int.class, boolean.class);
                h[0] = l.findStaticGetter(config, "isModEnabled", boolean.class);
                h[1] = l.findStaticGetter(config, "isFadeEnabled", boolean.class);
                h[2] = l.findStatic(hook, "isDHSSAOEnabled", bool);
                h[3] = l.findStatic(hook, "isDHRenderingEnabled", bool);
                h[4] = l.findStatic(hook, "isIrisShaderPackInUse", bool);
                h[5] = l.findStatic(utils, "cameraPosition", MethodType.methodType(Vec3.class));
                h[6] = l.findStatic(utils, "chunkRenderDistance", integer);
                h[7] = l.findStatic(utils, "mainTargetWidth", integer);
                h[8] = l.findStatic(utils, "mainTargetHeight", integer);
                h[9] = l.findStatic(state, "getFader", MethodType.methodType(fader, long.class)).asType(MethodType.methodType(Object.class, long.class));
                h[10] = l.findVirtual(fader, "calculateAndGetDelta", MethodType.methodType(long.class)).asType(MethodType.methodType(long.class, Object.class));
                h[11] = l.findVirtual(fader, "incrementAnimationOffset", MethodType.methodType(float[].class, long.class, boolean.class))
                        .asType(MethodType.methodType(float[].class, Object.class, long.class, boolean.class));
                h[12] = l.findVirtual(fader, "incrementFadeCoeff", MethodType.methodType(float.class, long.class, boolean.class))
                        .asType(MethodType.methodType(float.class, Object.class, long.class, boolean.class));
                h[13] = l.findVirtual(fader, "setRenderedBefore", MethodType.methodType(void.class)).asType(MethodType.methodType(void.class, Object.class));
                h[14] = l.findVirtual(ext, "bindUniforms", MethodType.methodType(void.class, float.class, float.class, float.class, float.class))
                        .asType(MethodType.methodType(void.class, Object.class, float.class, float.class, float.class, float.class));
                h[15] = l.findStatic(sky, "getInstance", MethodType.methodType(sky)).asType(MethodType.methodType(Object.class));
                h[16] = l.findStatic(sky, "bind", unitArg);
                h[17] = l.findStatic(sky, "bindAttachment", unitArg);
                h[18] = l.findStatic(sky, "getTextureId", integer);
                h[19] = l.findVirtual(sky, "blitFromTexture", blit).asType(blitAs);
                h[20] = l.findVirtual(sky, "blitFromFramebuffer", blit).asType(blitAs);
                ok = true;
            } catch (Throwable t) {
                BROKEN.set(true);
                Camafy.LOGGER.warn("[Camafy] Chunks Fade In's LOD fade on Distant Horizons 3.4 stands down: {}", t.toString());
            }
            OK = ok;
            PROGRAM_EXT = ext;
            MOD_ENABLED = h[0];
            FADE_ENABLED = h[1];
            DH_SSAO = h[2];
            DH_RENDERING = h[3];
            IRIS_PACK = h[4];
            CAMERA = h[5];
            RENDER_DISTANCE = h[6];
            TARGET_WIDTH = h[7];
            TARGET_HEIGHT = h[8];
            GET_FADER = h[9];
            DELTA = h[10];
            OFFSET = h[11];
            COEFF = h[12];
            RENDERED = h[13];
            BIND_UNIFORMS = h[14];
            SKY_INSTANCE = h[15];
            SKY_BIND = h[16];
            SKY_BIND_ATTACHMENT = h[17];
            SKY_TEXTURE = h[18];
            SKY_BLIT_TEXTURE = h[19];
            SKY_BLIT_FRAMEBUFFER = h[20];
        }

        private static Class<?> cls(String name) throws ClassNotFoundException {
            return Class.forName(CFI + name, true, ChunksFadeInDhLods.class.getClassLoader());
        }
    }

    private static boolean usable() {
        return !BROKEN.get() && Cfi.OK;
    }

    private static void fail(String what, Throwable t) {
        if (BROKEN.compareAndSet(false, true)) {
            Camafy.LOGGER.warn("[Camafy] Chunks Fade In's LOD fade on Distant Horizons 3.4 stands down ({}): {}", what, t.toString());
        }
    }

    private static boolean fading() throws Throwable {
        return (boolean) Cfi.MOD_ENABLED.invokeExact() && (boolean) Cfi.FADE_ENABLED.invokeExact();
    }

    // ---- LOD sections ----

    /** A new LOD section's fader (on whichever thread DH makes the section), or null. */
    public static Object faderFor(long sectionPos) {
        if (!usable()) return null;
        try {
            Object fader = (Object) Cfi.GET_FADER.invokeExact(sectionPos);
            sections++;
            return fader;
        } catch (Throwable t) {
            fail("making a LOD section's fader", t);
            return null;
        }
    }

    /** A LOD section's width in chunks, from DH's own section position class (named by the caller). */
    public static int chunkWidth(long sectionPos, String dhSectionPosClass) {
        if (!usable()) return 1;
        try {
            MethodHandle width = chunkWidth;
            if (width == null) {
                Class<?> c = Class.forName(dhSectionPosClass, true, ChunksFadeInDhLods.class.getClassLoader());
                chunkWidth = width = MethodHandles.publicLookup().findStatic(c, "getChunkWidth", MethodType.methodType(int.class, long.class));
            }
            return (int) width.invokeExact(sectionPos);
        } catch (Throwable t) {
            fail("reading a LOD section's width", t);
            return 1;
        }
    }

    /** DH's terrain program starts drawing a pass (render thread): the program, and under a shader pack its LOD programs. */
    public static void passStart(Object dhProgram) {
        passThread = null;
        passProgram = null;
        passIrisPrograms = null;
        if (!usable()) return;
        try {
            if (!(boolean) Cfi.MOD_ENABLED.invokeExact()) return;
            Vec3 camera = (Vec3) Cfi.CAMERA.invokeExact();
            camChunkX = (int) Math.floor(camera.x / 16.0);
            camChunkZ = (int) Math.floor(camera.z / 16.0);
            renderDistance = (int) Cfi.RENDER_DISTANCE.invokeExact();
            if ((boolean) Cfi.IRIS_PACK.invokeExact()) {
                Object iris = Iris.dhCompat();
                if (iris != null) passIrisPrograms = new Object[]{Iris.call(iris, "getSolidShader"), Iris.call(iris, "getShadowShader"),
                        Iris.call(iris, "getTranslucentShader")};
            }
            passProgram = dhProgram;
            passThread = Thread.currentThread();
        } catch (Throwable t) {
            fail("starting a LOD pass", t);
        }
    }

    public static void passEnd() {
        passThread = null;
        passProgram = null;
        passIrisPrograms = null;
        report();
    }

    /**
     * DH is about to draw a LOD section's buffers in the pass: its fader moves on and its fade goes to the LOD program
     * (Chunks Fade In's {@code LodBufferContainerExt.bind}). Outside a pass on the render thread (DH's culling and
     * upload ask for the same buffers) nothing happens.
     */
    public static void bind(Object fader, int chunkX, int chunkZ, int chunkWidth) {
        if (fader == null || passThread != Thread.currentThread() || BROKEN.get()) return;
        Object program = passProgram;
        if (program == null) return;
        try {
            long delta = (long) Cfi.DELTA.invokeExact(fader);
            boolean inRenderDistance = inRenderDistance(chunkX, chunkZ, chunkWidth);
            float[] xyz = (float[]) Cfi.OFFSET.invokeExact(fader, delta, inRenderDistance);
            float w = (float) Cfi.COEFF.invokeExact(fader, delta, inRenderDistance);
            Cfi.RENDERED.invokeExact(fader);
            Object[] iris = passIrisPrograms;
            if (iris != null) {
                for (Object p : iris) {
                    if (p != null && Cfi.PROGRAM_EXT.isInstance(p)) Cfi.BIND_UNIFORMS.invokeExact(p, xyz[0], xyz[1], xyz[2], w);
                }
            } else if (Cfi.PROGRAM_EXT.isInstance(program)) {
                Cfi.BIND_UNIFORMS.invokeExact(program, xyz[0], xyz[1], xyz[2], w);
            }
            binds++;
        } catch (Throwable t) {
            fail("fading a LOD section", t);
        }
    }

    /** Chunks Fade In's test, with the camera and render distance read at the start of the pass. */
    private static boolean inRenderDistance(int chunkX, int chunkZ, int chunkWidth) {
        int bx = chunkX, bz = chunkZ;
        if (bx < camChunkX) bx += chunkWidth;
        if (bz < camChunkZ) bz += chunkWidth;
        return Math.abs(camChunkX - bx) <= renderDistance && Math.abs(camChunkZ - bz) <= renderDistance;
    }

    // ---- DH's whole LOD pass ----

    /** Before DH's first opaque LOD pass: Chunks Fade In's fade target attached where DH's terrain shader writes it (SSAO on). */
    public static void beforeOpaqueLods() {
        if (!usable()) return;
        try {
            if (fading() && (boolean) Cfi.DH_SSAO.invokeExact()) Cfi.SKY_BIND_ATTACHMENT.invokeExact(FADE_ATTACHMENT);
        } catch (Throwable t) {
            fail("attaching the fade target", t);
        }
    }

    /**
     * After DH's LOD pass is cleaned up: DH's picture copied into Chunks Fade In's {@code SkyFBO} (a shader pack's solid
     * LOD framebuffer under a shader pack), what vanilla chunks fade in from. DH's meta renderer is named by the caller.
     */
    public static void afterLods(String dhMetaRendererClass) {
        if (!usable()) return;
        try {
            if (!fading() || !(boolean) Cfi.DH_RENDERING.invokeExact()) return;
            Object fbo = (Object) Cfi.SKY_INSTANCE.invokeExact();
            if (fbo == null) return;
            int width = (int) Cfi.TARGET_WIDTH.invokeExact(), height = (int) Cfi.TARGET_HEIGHT.invokeExact();
            if ((boolean) Cfi.IRIS_PACK.invokeExact()) {
                Object iris = Iris.dhCompat();
                if (iris == null) return;
                Object wrapper = Iris.call(iris, "getSolidFBWrapper");
                int id = (int) wrapper.getClass().getMethod("getId").invoke(wrapper);
                Cfi.SKY_BLIT_FRAMEBUFFER.invokeExact(fbo, id, width, height, false);
            } else {
                if (activeColorTexture == null) {
                    Class<?> c = Class.forName(dhMetaRendererClass, true, ChunksFadeInDhLods.class.getClassLoader());
                    metaRenderer = c.getField("INSTANCE").get(null);
                    activeColorTexture = c.getMethod("getActiveColorTextureId");
                }
                int texture = (int) activeColorTexture.invoke(metaRenderer);
                Cfi.SKY_BLIT_TEXTURE.invokeExact(fbo, texture, width, height, true);
            }
            blits++;
        } catch (Throwable t) {
            fail("copying DH's picture for fading chunks", t);
        }
    }

    // ---- DH's SSAO ----

    /** DH's SSAO shader has set its uniforms (its program bound): Chunks Fade In's fade and colour samplers. */
    public static void ssaoUniforms() {
        if (!usable()) return;
        try {
            if (!fading() || !(boolean) Cfi.DH_SSAO.invokeExact()) return;
            int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            if (program != ssaoProgram) {
                ssaoProgram = program;
                ssaoFadeLoc = GL20.glGetUniformLocation(program, "cfi_fadeTex");
                ssaoColorLoc = GL20.glGetUniformLocation(program, "cfi_dhColorTex");
            }
            if (ssaoFadeLoc != -1) GL20.glUniform1i(ssaoFadeLoc, FADE_UNIT);
            if (ssaoColorLoc != -1) GL20.glUniform1i(ssaoColorLoc, DH_COLOR_UNIT);
            ssaoPasses++;
        } catch (Throwable t) {
            fail("DH's SSAO uniforms", t);
        }
    }

    /** DH's SSAO shader is about to draw: the fade texture on its unit, and the texture bound before it on DH's colour unit. */
    public static void ssaoTextures() {
        if (!usable()) return;
        try {
            if (!fading()) return;
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            Cfi.SKY_BIND.invokeExact(FADE_UNIT);
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + DH_COLOR_UNIT);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
        } catch (Throwable t) {
            fail("DH's SSAO textures", t);
        }
    }

    /** DH's SSAO apply shader has set its uniforms: Chunks Fade In's fade sampler. */
    public static void ssaoApplyUniforms() {
        if (!usable()) return;
        try {
            if (!fading() || !(boolean) Cfi.DH_SSAO.invokeExact()) return;
            int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            if (program != applyProgram) {
                applyProgram = program;
                applyFadeLoc = GL20.glGetUniformLocation(program, "cfi_fadeTex");
            }
            if (applyFadeLoc != -1) GL20.glUniform1i(applyFadeLoc, FADE_UNIT);
        } catch (Throwable t) {
            fail("DH's SSAO apply uniforms", t);
        }
    }

    /** DH's SSAO apply shader is about to draw: the fade texture on its unit. */
    public static void ssaoApplyTexture() {
        if (!usable()) return;
        try {
            if (!fading()) return;
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + FADE_UNIT);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) Cfi.SKY_TEXTURE.invokeExact());
        } catch (Throwable t) {
            fail("DH's SSAO apply texture", t);
        }
    }

    /** DH's SSAO apply shader draws its quad: blended by the fade (Chunks Fade In's blend function). */
    public static void ssaoApplyBlend() {
        if (!usable()) return;
        try {
            if (fading()) GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
        } catch (Throwable t) {
            fail("DH's SSAO apply blend", t);
        }
    }

    /** How many LOD sections got a fader, LOD section binds, copies for fading chunks and SSAO passes (the harness reads it). */
    public static long[] counts() {
        return new long[]{sections, binds, blits, ssaoPasses};
    }

    /** One line in the log once DH has drawn a while, so a run shows the LOD fade working. */
    private static void report() {
        if (reported || binds < 20_000) return;
        reported = true;
        Camafy.LOGGER.info("[Camafy] Chunks Fade In on Distant Horizons 3.4: {} LOD sections with a fader, {} section fades bound, {} copies of"
                + " DH's picture for fading chunks, {} SSAO passes", sections, binds, blits, ssaoPasses);
    }

    /** Iris's (Oculus') DH compat, reached by name as Chunks Fade In reaches it, only under a shader pack. */
    private static final class Iris {
        static Object dhCompat() throws ReflectiveOperationException {
            ClassLoader loader = ChunksFadeInDhLods.class.getClassLoader();
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris", true, loader);
            Object manager = iris.getMethod("getPipelineManager").invoke(null);
            Object pipeline = ((Optional<?>) manager.getClass().getMethod("getPipeline").invoke(manager)).orElse(null);
            if (pipeline == null) return null;
            Class<?> pipelineType = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPipeline", true, loader);
            Object compat = pipelineType.getMethod("getDHCompat").invoke(pipeline);
            if (compat == null) return null;
            return Class.forName("net.irisshaders.iris.compat.dh.DHCompat", true, loader).getMethod("getInstance").invoke(compat);
        }

        static Object call(Object target, String method) throws ReflectiveOperationException {
            return Class.forName("net.irisshaders.iris.compat.dh.DHCompatInternal", true, ChunksFadeInDhLods.class.getClassLoader())
                    .getMethod(method).invoke(target);
        }
    }
}
