package net.camacraft.camafy.light;

import net.minecraft.world.level.Level;

/**
 * A light whose colour runs smoothly round the rainbow (0.1.155): red, yellow, green, cyan, blue, magenta and back to red,
 * once in a period of some seconds. It is a colour like any other in a {@link LightSource}'s {@code rgb}, given as a code that
 * holds the period and where in the round the light starts; the dynamic lighting mod works the colour out where the light is
 * drawn, every frame on the client from the game's time ({@link #rgbAt}), so nothing is sent per tick and two rainbow lights
 * with the same period and phase show the same colour on every client. Light blocks placed for players without the client
 * mod are plain light: they have no colour.
 *
 * <p>Use {@link LightSource#rainbow(float, float)} on a light, or {@link #code} where a colour is an {@code int}. A code is a
 * positive {@code int} with {@link #MARK} set, so it is never -1 (the default colour) and never a plain {@code 0xRRGGBB}:
 * whoever reads a light's colour asks {@link #is} first, or takes {@link LightSource#colorAt} / {@link #shown}.
 *
 * <p>The round is gentle by rule: no faster than once in {@link #MIN_SECONDS} seconds (the brightness of the colours rises and
 * falls twice a round, at yellow and at cyan, so one round in two seconds is a slow swell, never a flash). The colours are
 * the hue wheel at {@link #SATURATION}: each keeps a little of the other two channels, so a blue light is not lost in the dark.
 */
public final class Rainbow {
    /** The bit that marks an {@code rgb} as a rainbow; the period and the phase are in the low 24 bits. */
    public static final int MARK = 0x40000000;
    /** The period a rainbow takes when none is given: once round in six seconds. */
    public static final float DEFAULT_SECONDS = 6f;
    /** The shortest period: anything faster is held at this. */
    public static final float MIN_SECONDS = 2f;
    /** The longest period a code holds. */
    public static final float MAX_SECONDS = 400f;
    /** How saturated the colours are (1 = pure hues); the rest is white in every channel. */
    public static final float SATURATION = 0.85f;

    private static final int PHASE_STEPS = 4096;

    private Rainbow() {}

    /**
     * A rainbow's code: once round in {@code seconds} (held between {@link #MIN_SECONDS} and {@link #MAX_SECONDS}, to a tenth
     * of a second), starting {@code phase} of the way round (0 to 1; 0 is red at the start of the game's clock). Two lights with
     * the same code change colour together; give them different phases to have them out of step.
     */
    public static int code(float seconds, float phase) {
        float s = Float.isFinite(seconds) ? Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, seconds)) : DEFAULT_SECONDS;
        int tenths = Math.max(1, Math.min(0xFFF, Math.round(s * 10f)));
        double p = Double.isFinite(phase) ? phase - Math.floor(phase) : 0.0;
        int steps = (int) Math.round(p * PHASE_STEPS) & (PHASE_STEPS - 1);
        return MARK | tenths << 12 | steps;
    }

    /** A rainbow's code once round in {@code seconds}, starting at red. */
    public static int code(float seconds) {
        return code(seconds, 0f);
    }

    /** The default rainbow: once round in {@link #DEFAULT_SECONDS}, starting at red. */
    public static int code() {
        return code(DEFAULT_SECONDS, 0f);
    }

    /** Whether a light's {@code rgb} is a rainbow's code. */
    public static boolean is(int rgb) {
        return rgb > 0 && (rgb & MARK) != 0;
    }

    /** A code's period in seconds. */
    public static float seconds(int code) {
        return Math.max(MIN_SECONDS, ((code >>> 12) & 0xFFF) / 10f);
    }

    /** A code's phase, 0 to 1. */
    public static float phase(int code) {
        return (code & (PHASE_STEPS - 1)) / (float) PHASE_STEPS;
    }

    /**
     * The colour ({@code 0xRRGGBB}) of a rainbow at a moment given in the game's ticks (fractional between ticks: see
     * {@link #ticks}); any other {@code rgb} is given back as it is.
     */
    public static int rgbAt(int code, double ticks) {
        if (!is(code)) return code;
        double turn = ticks / (seconds(code) * 20.0) + phase(code);
        return hue(turn - Math.floor(turn));
    }

    /** {@link #rgbAt} at the moment of a frame of a level (the client's drawing; {@code partialTick} 1 is the tick itself). */
    public static int rgbAt(int code, Level level, float partialTick) {
        return is(code) ? rgbAt(code, ticks(level, partialTick)) : code;
    }

    /**
     * The game's time at a moment of the frame, in ticks: the level's game time, less the part of the tick the frame has not
     * reached ({@code partialTick} 0 is where the last tick began, as entities are drawn). Smooth from frame to frame and from
     * one tick into the next; it stops while the game is paused or its ticks are frozen, as the world does.
     */
    public static double ticks(Level level, float partialTick) {
        long time = level == null ? 0L : level.getGameTime();
        if (!(partialTick < 1f)) return time;
        return time - 1.0 + Math.max(0f, partialTick);
    }

    /** A colour as drawn: a rainbow's colour at {@code ticks}, any other {@code rgb} as it is. */
    public static int shown(int rgb, double ticks) {
        return rgbAt(rgb, ticks);
    }

    /** The hue wheel's colour {@code turn} of the way round (0 red, 1/6 yellow, 1/3 green, 1/2 cyan, 2/3 blue, 5/6 magenta), at {@link #SATURATION}. */
    public static int hue(double turn) {
        double h = (turn - Math.floor(turn)) * 6.0;
        int sector = Math.min(5, (int) h);
        double f = h - sector;
        double r, g, b;
        switch (sector) {
            case 0 -> { r = 1; g = f; b = 0; }
            case 1 -> { r = 1 - f; g = 1; b = 0; }
            case 2 -> { r = 0; g = 1; b = f; }
            case 3 -> { r = 0; g = 1 - f; b = 1; }
            case 4 -> { r = f; g = 0; b = 1; }
            default -> { r = 1; g = 0; b = 1 - f; }
        }
        double white = 1.0 - SATURATION;
        int ri = (int) Math.round((white + r * SATURATION) * 255.0);
        int gi = (int) Math.round((white + g * SATURATION) * 255.0);
        int bi = (int) Math.round((white + b * SATURATION) * 255.0);
        return ri << 16 | gi << 8 | bi;
    }
}
