package net.camacraft.camafy.weather;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.season.Seasons;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * What falls from a weather cell where it rains. Vanilla decides rain or snow per position from
 * the biome's temperature ({@link Biome#getPrecipitationAt}); a cell can keep that rule or force
 * one kind.
 */
public enum Precipitation {
    /** Vanilla's rule: rain, snow where it is cold enough, nothing in biomes without precipitation. */
    BIOME,
    /**
     * Always rain, even in cold or dry biomes (a monsoon); with a snow line ({@link WeatherType.Builder#snowLine}, 0.1.64)
     * snow where it is colder than the line, in every biome.
     */
    RAIN,
    /**
     * Always snow. Snow also settles and water freezes under the cell in biomes too warm for vanilla
     * snow. With a snow line ({@link WeatherType.Builder#snowLine}, 0.1.64; a blizzard) rain where it
     * is warmer than the line.
     */
    SNOW,
    /** Nothing falls (a sandstorm, a heatwave, fog). */
    NONE;

    /** This rule resolved at a position: {@link #RAIN}, {@link #SNOW} or {@link #NONE}. */
    public Precipitation resolve(Biome biome, BlockPos pos) {
        if (this != BIOME) return this;
        return of(biome.getPrecipitationAt(pos));
    }

    /**
     * This rule resolved at a position with the season in it ({@link Seasons#precipitation}): a temperate biome snows in a
     * Serene Seasons winter, a tropical one is dry or wet at its peaks. What every Camafy weather check uses (0.1.59).
     */
    public Precipitation resolve(Level level, Holder<Biome> biome, BlockPos pos) {
        if (this != BIOME) return this;
        return of(Seasons.precipitation(level, biome, pos));
    }

    /**
     * Vanilla's snow line: a biome temperature (height-adjusted, with the season in it) below which what falls is snow
     * ({@code Biome.warmEnoughToRain}). The usual {@link WeatherType.Builder#snowLine}.
     *
     * @since 0.1.64
     */
    public static final float VANILLA_SNOW_LINE = 0.15F;

    /**
     * This rule resolved at a position for a cell whose type has a snow line ({@link WeatherType#snowLine}): a forced
     * {@link #RAIN} or {@link #SNOW} falls as snow where the season's temperature there ({@link Seasons#temperature}) is
     * below {@code snowLine}, as rain at or above it (it still falls in a dry biome, as a forced kind always has);
     * {@link #BIOME} and {@link #NONE} as {@link #resolve(Level, Holder, BlockPos)}. A NaN line, or the switch
     * {@code weather.forcedPrecipitationFollowsTheSnowLine} off, keeps the forced kind at every temperature (Camafy before
     * 0.1.64). The owner, 2026-10-30: "If rain tries falling during a snow season, it just becomes snow, and if snow
     * tries falling in summer, it just becomes rain".
     *
     * @since 0.1.64
     */
    public Precipitation resolve(Level level, Holder<Biome> biome, BlockPos pos, float snowLine) {
        if (this == BIOME) return of(Seasons.precipitation(level, biome, pos));
        if (this == NONE || Float.isNaN(snowLine) || !CamafyConfig.weatherSnowLines()) return this;
        return Seasons.temperature(level, biome, pos) < snowLine ? SNOW : RAIN;
    }

    private static Precipitation of(Biome.Precipitation vanilla) {
        return switch (vanilla) {
            case RAIN -> RAIN;
            case SNOW -> SNOW;
            case NONE -> NONE;
        };
    }

    /** The vanilla enum for a resolved kind ({@link #BIOME} maps to {@code NONE}). */
    public Biome.Precipitation toVanilla() {
        return switch (this) {
            case RAIN -> Biome.Precipitation.RAIN;
            case SNOW -> Biome.Precipitation.SNOW;
            default -> Biome.Precipitation.NONE;
        };
    }
}
