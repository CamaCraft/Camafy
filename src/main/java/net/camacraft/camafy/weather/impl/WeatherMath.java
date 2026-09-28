package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.CellProfile;
import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.WeatherCell;
import net.minecraft.util.Mth;

/**
 * How cells layer over the background weather at a point, for each weather level vanilla reads.
 * Cells are applied in ascending priority; each one either replaces the value so far (blended by
 * its intensity there, so its edge is a smooth transition) or, for overlay types, raises it to its
 * own level × intensity. Allocation-free: this runs inside {@code Level.getRainLevel}.
 */
public final class WeatherMath {
    public static final int RAIN = 0, THUNDER = 1, DARK_RAIN = 2, DARK_THUNDER = 3;

    private WeatherMath() {}

    public static float blend(WeatherCell[] cells, double x, double y, double z, float partialTick, float background, int channel) {
        float v = background;
        for (WeatherCell cell : cells) {
            float i = cell.intensityAt(x, y, z, partialTick);
            if (i <= 0.0F) continue;
            CellProfile p = cell.profile();
            float target = target(p, channel);
            v = p.replacesBackground() ? v + (target - v) * i : Math.max(v, target * i);
        }
        return v;
    }

    /** A cell's own level on a channel, at full intensity. */
    public static float target(CellProfile p, int channel) {
        return switch (channel) {
            case RAIN -> p.rain();
            case THUNDER -> p.thunder();
            // Darkening in vanilla units: the first unit darkens like rain, the second like thunder on top.
            case DARK_RAIN -> Math.min(1.0F, p.skyDarkening());
            case DARK_THUNDER -> Mth.clamp(p.skyDarkening() - 1.0F, 0.0F, 1.0F);
            default -> 0.0F;
        };
    }

    /**
     * What falls at a point, before resolving {@link Precipitation#BIOME}: the kind of the
     * highest-priority cell that has a say in precipitation and is at least half strength there.
     */
    public static Precipitation kind(WeatherCell[] cells, double x, double y, double z, float partialTick) {
        Precipitation kind = Precipitation.BIOME;
        for (WeatherCell cell : cells) {
            CellProfile p = cell.profile();
            if (!p.affectsPrecipitation()) continue;
            if (cell.intensityAt(x, y, z, partialTick) >= 0.5F) kind = p.precipitation();
        }
        return kind;
    }

    /** Whether any cell has a non-zero intensity at the point. */
    public static boolean covered(WeatherCell[] cells, double x, double y, double z) {
        for (WeatherCell cell : cells) {
            if (cell.intensityAt(x, y, z, 1.0F) > 0.0F) return true;
        }
        return false;
    }
}
