package net.camacraft.camafy.util.color;

import java.util.Locale;

/**
 * Packed {@code 0xAARRGGBB} colour maths. Dist-neutral: safe on a dedicated server
 * (damage-message colours, meteor colours) as well as in HUD code.
 */
public final class Argb {
    /** The font draws any alpha below this as fully opaque, so fades must stop drawing here. */
    public static final int MIN_FONT_ALPHA = 4;

    private Argb() {}

    public static int alpha(int argb) { return (argb >>> 24) & 0xFF; }
    public static int red(int argb) { return (argb >> 16) & 0xFF; }
    public static int green(int argb) { return (argb >> 8) & 0xFF; }
    public static int blue(int argb) { return argb & 0xFF; }

    public static int pack(int a, int r, int g, int b) {
        return (clamp255(a) << 24) | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    public static int opaque(int rgb) {
        return 0xFF000000 | (rgb & 0xFFFFFF);
    }

    public static int withAlpha(int argb, int alpha) {
        return (clamp255(alpha) << 24) | (argb & 0xFFFFFF);
    }

    /** Replaces the alpha with {@code alpha01 * 255}. */
    public static int withAlpha(int argb, float alpha01) {
        return withAlpha(argb, Math.round(clamp01(alpha01) * 255.0F));
    }

    /** Multiplies the existing alpha by {@code factor} (for fading an already translucent colour). */
    public static int fade(int argb, float factor) {
        return withAlpha(argb, Math.round(alpha(argb) * clamp01(factor)));
    }

    /** False once a fade has reached the alpha the font would draw as opaque. */
    public static boolean fontVisible(int argb) {
        return alpha(argb) >= MIN_FONT_ALPHA;
    }

    /** Interpolates all four channels; {@code t} is clamped to [0, 1]. */
    public static int lerp(float t, int from, int to) {
        t = clamp01(t);
        return pack(
                (int) (alpha(from) + (alpha(to) - alpha(from)) * t),
                (int) (red(from) + (red(to) - red(from)) * t),
                (int) (green(from) + (green(to) - green(from)) * t),
                (int) (blue(from) + (blue(to) - blue(from)) * t));
    }

    /**
     * Interpolates RGB only and returns an opaque colour. This is the exact maths the Better
     * Toss and Nice Catch bars were drawn with, so bars that move to Camafy look the same.
     */
    public static int lerpRgb(float t, int from, int to) {
        t = clamp01(t);
        int r = (int) (red(from) + (red(to) - red(from)) * t);
        int g = (int) (green(from) + (green(to) - green(from)) * t);
        int b = (int) (blue(from) + (blue(to) - blue(from)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Evenly spaced gradient stops; {@code t = 0} is the first stop, {@code t = 1} the last. */
    public static int gradient(float t, int... stops) {
        if (stops.length == 0) return 0xFFFFFFFF;
        if (stops.length == 1) return stops[0];
        float scaled = clamp01(t) * (stops.length - 1);
        int i = Math.min((int) scaled, stops.length - 2);
        return lerp(scaled - i, stops[i], stops[i + 1]);
    }

    /** Scales RGB up by {@code 1 + amount} and lifts it by 30 (the bar-highlight formula); opaque. */
    public static int brighten(int argb, float amount) {
        int r = Math.min(255, (int) (red(argb) * (1.0F + amount)) + 30);
        int g = Math.min(255, (int) (green(argb) * (1.0F + amount)) + 30);
        int b = Math.min(255, (int) (blue(argb) * (1.0F + amount)) + 30);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Scales RGB down by {@code 1 - amount} (the bar-shadow formula); opaque. */
    public static int darken(int argb, float amount) {
        int r = (int) (red(argb) * (1.0F - amount));
        int g = (int) (green(argb) * (1.0F - amount));
        int b = (int) (blue(argb) * (1.0F - amount));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * Parses a colour typed by a player into a config file. Accepts an optional {@code #} or
     * {@code 0x} prefix, then {@code RGB}, {@code RRGGBB} (both opaque) or {@code AARRGGBB}.
     * Anything else returns {@code fallback}.
     */
    public static int parse(String text, int fallback) {
        if (text == null) return fallback;
        String s = text.trim();
        if (s.startsWith("#")) s = s.substring(1);
        else if (s.regionMatches(true, 0, "0x", 0, 2)) s = s.substring(2);
        if (!s.matches("(?i)[0-9a-f]+")) return fallback;
        try {
            return switch (s.length()) {
                case 3 -> {
                    int rgb = Integer.parseInt(s, 16);
                    int r = (rgb >> 8) & 0xF, g = (rgb >> 4) & 0xF, b = rgb & 0xF;
                    yield 0xFF000000 | (r * 17 << 16) | (g * 17 << 8) | b * 17;
                }
                case 6 -> 0xFF000000 | Integer.parseInt(s, 16);
                case 8 -> (int) Long.parseLong(s, 16);
                default -> fallback;
            };
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Whether {@link #parse} would accept the text (for config validators). */
    public static boolean isValid(String text) {
        return parse(text, 0) != 0 || parse(text, 1) != 1;
    }

    /** {@code AARRGGBB} hex, for writing a colour back to a config file. */
    public static String toHex(int argb) {
        return String.format(Locale.ROOT, "%08X", argb);
    }

    /** Hue, saturation and value, each in [0, 1]. */
    public static float[] toHsv(int argb) {
        float r = red(argb) / 255.0F, g = green(argb) / 255.0F, b = blue(argb) / 255.0F;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float h;
        if (delta == 0.0F) h = 0.0F;
        else if (max == r) h = ((g - b) / delta) % 6.0F;
        else if (max == g) h = (b - r) / delta + 2.0F;
        else h = (r - g) / delta + 4.0F;
        h /= 6.0F;
        if (h < 0.0F) h += 1.0F;
        return new float[]{h, max == 0.0F ? 0.0F : delta / max, max};
    }

    /** An opaque colour from hue, saturation and value, each in [0, 1] (hue wraps). */
    public static int fromHsv(float h, float s, float v) {
        h = (h % 1.0F + 1.0F) % 1.0F * 6.0F;
        s = clamp01(s);
        v = clamp01(v);
        int sector = (int) h;
        float f = h - sector;
        float p = v * (1 - s), q = v * (1 - s * f), u = v * (1 - s * (1 - f));
        float r, g, b;
        switch (sector) {
            case 0 -> { r = v; g = u; b = p; }
            case 1 -> { r = q; g = v; b = p; }
            case 2 -> { r = p; g = v; b = u; }
            case 3 -> { r = p; g = q; b = v; }
            case 4 -> { r = u; g = p; b = v; }
            default -> { r = v; g = p; b = q; }
        }
        return pack(255, Math.round(r * 255), Math.round(g * 255), Math.round(b * 255));
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : Math.min(v, 255);
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(v, 1.0F);
    }
}
