package net.camacraft.camafy.client.anim;

import net.camacraft.camafy.util.anim.Approach;
import net.minecraft.client.Minecraft;

/**
 * A value that moves toward a target at a fixed speed in units per <em>second</em> of real time,
 * for HUD fades. Counting time rather than frames is what makes a fade take as long at 30 fps as
 * at 240, and counting from the frame's clock rather than game ticks keeps it moving while the
 * game is paused, so a fade-out can't freeze on screen behind the pause menu (both reasons Binders
 * and MKW ended up doing this by hand). Call {@link #update} once per frame.
 *
 * <ul>
 *   <li>Rising and falling may have different speeds.</li>
 *   <li>One step never covers more than {@link #maxStep} seconds (0.1 s by default), so the first
 *       frame after a hitch, or after the element went unrendered for a while, doesn't jump.</li>
 *   <li>The very first update moves by one 60 fps frame's worth, so a fade starts on its first frame.</li>
 *   <li>{@link #freezeWhilePaused()} stops it while the game is paused instead.</li>
 * </ul>
 * Not thread-safe; render thread only.
 */
public final class AnimatedFloat {
    private static final float FIRST_STEP_SECONDS = 0.016F;

    private final float risePerSecond;
    private final float fallPerSecond;
    private float maxStepSeconds = 0.1F;
    private boolean freezeWhilePaused;
    private float value;
    private long lastNanos = -1L;

    /** Same speed both ways; e.g. 2 takes half a second from 0 to 1. */
    public AnimatedFloat(float perSecond) {
        this(perSecond, perSecond);
    }

    public AnimatedFloat(float risePerSecond, float fallPerSecond) {
        this.risePerSecond = risePerSecond;
        this.fallPerSecond = fallPerSecond;
    }

    /** Caps a single step at this many seconds (default 0.1). */
    public AnimatedFloat maxStep(float seconds) {
        this.maxStepSeconds = seconds;
        return this;
    }

    /** Holds still while the game is paused. */
    public AnimatedFloat freezeWhilePaused() {
        this.freezeWhilePaused = true;
        return this;
    }

    /** Starts from {@code v} instead of 0. */
    public AnimatedFloat startAt(float v) {
        this.value = v;
        return this;
    }

    /** Moves toward {@code target} by the real time since the last update, and returns the new value. */
    public float update(float target) {
        long now = System.nanoTime();
        float dt = lastNanos < 0L ? FIRST_STEP_SECONDS : (now - lastNanos) / 1.0e9F;
        lastNanos = now;
        if (freezeWhilePaused && Minecraft.getInstance().isPaused()) dt = 0.0F;
        return step(target, Math.min(dt, maxStepSeconds));
    }

    /**
     * Moves toward {@code target} by exactly {@code seconds} (not capped), for callers that
     * measure time themselves. MKW's off-course fade, stepped by the frame's elapsed ticks, is
     * {@code new AnimatedFloat(5.0F).step(want, Math.min(mc.getDeltaFrameTime(), 1.0F) / 20.0F)}.
     */
    public float step(float target, float seconds) {
        if (seconds > 0.0F && value != target) {
            float speed = target > value ? risePerSecond : fallPerSecond;
            value = Approach.moveTowards(value, target, speed * seconds);
        }
        return value;
    }

    public float value() {
        return value;
    }

    /** Jumps straight to {@code v}; the clock keeps running. */
    public void set(float v) {
        this.value = v;
    }

    /** Back to {@code v} as if new: the next update is treated as the first. */
    public void reset(float v) {
        this.value = v;
        this.lastNanos = -1L;
    }
}
