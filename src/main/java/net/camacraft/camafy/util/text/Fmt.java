package net.camacraft.camafy.util.text;

import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Locale-independent number formatting for logs, debug output and gametests. A comma-decimal
 * locale would otherwise turn {@code "%.3f,%.3f"} into something no one can read back.
 */
public final class Fmt {
    private Fmt() {}

    public static String num(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    public static String num(double value, int decimals) {
        return String.format(Locale.ROOT, "%." + Math.max(0, decimals) + "f", value);
    }

    public static String vec(Vec3 v) {
        return v == null ? "null" : String.format(Locale.ROOT, "%.3f,%.3f,%.3f", v.x, v.y, v.z);
    }

    public static String vec(double x, double y, double z) {
        return String.format(Locale.ROOT, "%.3f,%.3f,%.3f", x, y, z);
    }

    /** {@code m:ss} for a duration in ticks. */
    public static String clock(long ticks) {
        long seconds = Math.max(0L, ticks) / 20L;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L);
    }
}
