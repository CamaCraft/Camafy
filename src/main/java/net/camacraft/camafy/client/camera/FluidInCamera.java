package net.camacraft.camafy.client.camera;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * One answer per camera state for {@link Camera#getFluidInCamera()} while a level is drawn
 * ({@code render.fluidInCameraOncePerFrame} in camafy-client.toml, read at the start of each frame's level pass;
 * {@code -Dcamafy.fluidInCameraOncePerFrame=false} leaves the mixins out). Mixins {@code client.camera.CameraFluidOncePerFrameMixin}
 * (the answer), {@code GameRendererFluidFrameMixin} (the window) and {@code ClientLevelFluidFrameMixin} (block changes).
 *
 * <p>About fifteen callers ask the camera which fluid it is in every frame: vanilla's fog colour and fog setup, Forge's fog
 * events (Alex's Mobs), Oculus' uniforms, Distant Horizons' fog state, Space Events' foggy liquids, Stellar View, Embeddium's
 * sky and clouds, Backported Clouds. Each answer reads up to six fluid states and five block states round the near plane,
 * and in the owner's pack every one of those reads goes through Valkyrien Skies' client chunk lookup, VS's
 * {@code fluid_camera_fix} (every empty read is retried in the nearby ships' coordinates) and Clockwork's wrap (a second
 * read): 9.2% of the render thread in the owner's profile of 2026-10-29.
 *
 * <p>The answer is kept only where it can't change: inside {@code GameRenderer.renderLevel} (after Valkyrien Skies has moved
 * its ships for the frame at the start of {@code render}; the window closes at the end of {@code renderLevel} and at both ends
 * of {@code render}), on the render thread, for the client's own level, and for exactly the camera state it was worked out
 * from: the camera object, whether it is set up, its level, its exact position and block position, its look, up and left
 * vectors (the near plane, which Vivecraft's second eye, Clockwork, Do a Barrel Roll and VS's seat camera all move), the
 * window size and the FOV option (the near plane's size). Any block change in the client level ({@code ClientLevel.setBlocksDirty},
 * which every changed block state passes) drops every kept answer. Anything else the answer reads is the world itself, which
 * nothing changes inside the level pass. Everything outside the window (ticks, the GUI, Create's Ponder world) is asked as
 * before. Mixins that wrap the whole method (Vivecraft's {@code XRCamera} override, VS's sealed-area grace) still run on every
 * call; only the method's body (the block reads, VS's and Clockwork's wraps in it) is skipped on a repeat.
 */
public final class FluidInCamera {
    private FluidInCamera() {
    }

    /** The harness's live override of the switch (null: the config). */
    public static volatile Boolean override;
    /** Every repeat also works the answer out uncached and counts any difference ({@code -Dcamafy.fluidInCameraVerify=true}, or the harness). */
    public static volatile boolean verify = Boolean.getBoolean("camafy.fluidInCameraVerify");
    /** Times the uncached answers (the harness). */
    public static volatile boolean timing;

    private static boolean windowOpen;
    private static boolean enabled;
    private static long epoch;
    /** Set while the verify pass asks the camera again: both hooks stand aside. */
    private static boolean bypass;

    private static long hits, computed, passed, mismatches, computeNanos, frames;
    private static long timingStart;

    /** The kept answer of one camera and the state it was worked out from. */
    public static final class Entry {
        long epoch = -1;
        boolean pending;
        long pendingEpoch;
        boolean initialized;
        Object level;
        double x, y, z;
        int bx, by, bz;
        float fx, fy, fz, ux, uy, uz, lx, ly, lz;
        int width, height, fov;
        FogType value;
    }

    // ---- the window -----------------------------------------------------------------------------

    /** The start of {@code GameRenderer.renderLevel}. */
    public static void openWindow() {
        epoch++;
        Boolean o = override;
        enabled = o != null ? o : CamafyClientConfig.fluidInCameraOncePerFrame();
        windowOpen = true;
        frames++;
    }

    /** The end of {@code renderLevel} and both ends of {@code GameRenderer.render}. */
    public static void closeWindow() {
        epoch++;
        windowOpen = false;
    }

    /** A block changed in the client level. */
    public static void blocksChanged() {
        epoch++;
    }

    // ---- the answer -----------------------------------------------------------------------------

    /**
     * At the head of {@code getFluidInCamera}: the kept answer for this exact camera state, or null to work it out (and
     * remember the state for {@link #store}).
     */
    public static FogType lookup(Entry e, Camera camera, boolean initialized, BlockGetter level, Vec3 position, BlockPos blockPos,
                                 Vector3f forwards, Vector3f up, Vector3f left) {
        if (bypass) return null;
        e.pending = false;
        if (!windowOpen || !enabled || !RenderSystem.isOnRenderThread()) {
            passed++;
            if (timing) timingStart = System.nanoTime();
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        if (level != mc.level || level == null) {
            passed++;
            if (timing) timingStart = System.nanoTime();
            return null;
        }
        Window window = mc.getWindow();
        int width = window.getWidth(), height = window.getHeight(), fov = mc.options.fov().get();
        if (e.epoch == epoch && e.initialized == initialized && e.level == level
                && e.x == position.x && e.y == position.y && e.z == position.z
                && e.bx == blockPos.getX() && e.by == blockPos.getY() && e.bz == blockPos.getZ()
                && e.fx == forwards.x && e.fy == forwards.y && e.fz == forwards.z
                && e.ux == up.x && e.uy == up.y && e.uz == up.z
                && e.lx == left.x && e.ly == left.y && e.lz == left.z
                && e.width == width && e.height == height && e.fov == fov) {
            hits++;
            if (verify) return verified(e, camera);
            return e.value;
        }
        e.pending = true;
        e.pendingEpoch = epoch;
        e.initialized = initialized;
        e.level = level;
        e.x = position.x;
        e.y = position.y;
        e.z = position.z;
        e.bx = blockPos.getX();
        e.by = blockPos.getY();
        e.bz = blockPos.getZ();
        e.fx = forwards.x;
        e.fy = forwards.y;
        e.fz = forwards.z;
        e.ux = up.x;
        e.uy = up.y;
        e.uz = up.z;
        e.lx = left.x;
        e.ly = left.y;
        e.lz = left.z;
        e.width = width;
        e.height = height;
        e.fov = fov;
        e.epoch = -1;
        if (timing) timingStart = System.nanoTime();
        return null;
    }

    /** At every return of {@code getFluidInCamera}: keeps the answer worked out for the state {@link #lookup} remembered. */
    public static void store(Entry e, FogType value) {
        if (bypass) return;
        if (timing) computeNanos += System.nanoTime() - timingStart;
        if (!e.pending) return;
        e.pending = false;
        computed++;
        // a block change while it was being worked out (none happen there, but then it isn't kept)
        if (e.pendingEpoch != epoch || value == null) return;
        e.value = value;
        e.epoch = epoch;
    }

    private static int loggedMismatches;

    private static FogType verified(Entry e, Camera camera) {
        FogType fresh;
        bypass = true;
        try {
            fresh = camera.getFluidInCamera();
        } finally {
            bypass = false;
        }
        if (fresh != e.value) {
            mismatches++;
            if (loggedMismatches++ < 10) {
                Camafy.LOGGER.warn("[camafy] fluid in camera: kept {} but the camera now answers {} at {} {} {}", e.value, fresh, e.x, e.y, e.z);
            }
        }
        return fresh;
    }

    // ---- what the harness reads -----------------------------------------------------------------

    /** {hits, computed inside or outside the window, passed through, mismatches, nanoseconds computing, level passes}. */
    public static long[] stats() {
        return new long[]{hits, computed, passed, mismatches, computeNanos, frames};
    }

    public static void resetStats() {
        hits = computed = passed = mismatches = computeNanos = frames = 0;
        loggedMismatches = 0;
    }

    /** Whether the switch was on at the start of the current or last level pass. */
    public static boolean enabled() {
        return enabled;
    }
}
