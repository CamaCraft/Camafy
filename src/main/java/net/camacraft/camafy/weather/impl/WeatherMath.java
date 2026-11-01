package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.CellProfile;
import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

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
        boolean precipitation = channel == RAIN || channel == THUNDER;
        for (WeatherCell cell : cells) {
            // what falls follows the precipitation floor (an overcast cell drops nothing); the darkening the ambience floor
            float i = precipitation ? cell.precipitationIntensityAt(x, y, z, partialTick) : cell.ambienceIntensityAt(x, y, z, partialTick);
            CellProfile p = cell.profile();
            if (i <= 0.0F) {
                // a replacing cell at its overcast still takes the background's rain away where it stands
                if (precipitation && p.replacesBackground()) {
                    float a = cell.ambienceIntensityAt(x, y, z, partialTick);
                    if (a > 0.0F) v = v + (0.0F - v) * a;
                }
                continue;
            }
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
            if (cell.precipitationIntensityAt(x, y, z, partialTick) >= 0.5F) kind = p.precipitation();
        }
        return kind;
    }

    /**
     * The cell whose rule decides what falls at a point ({@link #kind}: the highest-priority cell with a say in
     * precipitation that is at least half strength there), or null: the biome's rule.
     *
     * @since 0.1.64
     */
    public static @Nullable WeatherCell precipitationCell(WeatherCell[] cells, double x, double y, double z, float partialTick) {
        WeatherCell winner = null;
        for (WeatherCell cell : cells) {
            if (!cell.profile().affectsPrecipitation()) continue;
            if (cell.precipitationIntensityAt(x, y, z, partialTick) >= 0.5F) winner = cell;
        }
        return winner;
    }

    /**
     * What one cell drops at {@code pos}, resolved: its kind through its type's snow line ({@link WeatherType#snowLine};
     * a client without the type keeps the profile's forced kind) and the season's precipitation for
     * {@link Precipitation#BIOME}.
     *
     * @since 0.1.64
     */
    public static Precipitation fallsAs(Level level, WeatherCell cell, BlockPos pos) {
        WeatherType type = cell.type();
        return cell.profile().precipitation().resolve(level, level.getBiome(pos), pos, type == null ? Float.NaN : type.snowLine());
    }

    /**
     * What falls at a point, resolved ({@link Precipitation#RAIN}, {@link Precipitation#SNOW} or
     * {@link Precipitation#NONE}): the deciding cell's rule ({@link #fallsAs}), else the season's own. Every Camafy check
     * of rain or snow under the local weather goes through this, on both sides.
     *
     * @since 0.1.64
     */
    public static Precipitation resolvedKind(Level level, WeatherCell[] cells, BlockPos pos, double x, double y, double z, float partialTick) {
        WeatherCell cell = cells.length == 0 ? null : precipitationCell(cells, x, y, z, partialTick);
        return cell == null ? Precipitation.BIOME.resolve(level, level.getBiome(pos), pos) : fallsAs(level, cell, pos);
    }

    /** Whether any cell has a non-zero intensity at the point. */
    public static boolean covered(WeatherCell[] cells, double x, double y, double z) {
        for (WeatherCell cell : cells) {
            if (cell.intensityAt(x, y, z, 1.0F) > 0.0F) return true;
        }
        return false;
    }
}
