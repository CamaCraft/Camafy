package net.camacraft.camafy.mixin.client.panoramascreens;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Panorama Screens' panorama turns by the real time between frames, not by a timer value a loading screen leaves
 * behind (patch {@code panorama_screens_spin}, 0.1.130; Panorama Screens 1.0 only, {@code CamafyMixinPlugin}).
 *
 * <p>Panorama Screens draws the title screen's panorama behind every menu, loading screens included, and turns it in
 * its {@code GameRenderer} mixin, which calls {@code RotatingCubeMapRenderer.addPanoramaTime(float)} once per frame
 * a screen is drawn with {@code Minecraft.getDeltaFrameTime()}: the game timer's ticks between the starts of the last
 * two full frames. While a world loads, or while the integrated server shuts down, the game draws its frames with
 * {@code Minecraft.runTick(false)}, which skips {@code Timer.advanceTime}, so that value stays what the last full
 * frame left, frame after frame. When that frame came after a stall (a world left and loaded again at once: the
 * seconds of saving end up in the next full frame's delta, and that frame's client tick starts the load), every
 * loading frame adds the whole stall again: a three-second stall is 60 ticks, 6 degrees of turn per frame, a full
 * turn a second at 60 frames a second.
 *
 * <p>The argument is replaced by the real time since the last call, in ticks of 50 ms. Up to {@link #MAX_TICKS} that
 * is used as it is: at a steady frame rate it equals the timer's delta, so normal frames turn as before, and the
 * loading frames turn at the same speed. A longer gap means the panorama was not drawn for a while (the player was in
 * the world with no menu open) or the frame stalled: then the game's own value is used, but no more than
 * {@link #MAX_TICKS}, so a menu opened after play turns as before and a stall is a small step, never a spin. The first
 * call adds nothing. Render thread only (the renderer is Panorama Screens' singleton). Plain Mixin, by name.
 */
@Pseudo
@Mixin(targets = "me.juancarloscp52.panorama_screen.RotatingCubeMapRenderer", remap = false)
public abstract class PanoramaScreensRealTimeMixin {
    /** The most one call may add, in ticks (a quarter of a second, half a degree of the panorama's turn). */
    @Unique
    private static final float MAX_TICKS = 5.0F;
    @Unique
    private static final double NANOS_PER_TICK = 50_000_000.0;

    @Unique
    private long camafy$lastCallNanos;

    @ModifyVariable(method = "addPanoramaTime(F)V", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private float camafy$realTime(float given) {
        long now = System.nanoTime();
        long last = camafy$lastCallNanos;
        camafy$lastCallNanos = now;
        if (last == 0L) return 0.0F;
        float real = (float) ((now - last) / NANOS_PER_TICK);
        if (!(real >= 0.0F)) return 0.0F;
        if (real <= MAX_TICKS) return real;
        if (!(given >= 0.0F)) return 0.0F;
        return Math.min(given, MAX_TICKS);
    }
}
