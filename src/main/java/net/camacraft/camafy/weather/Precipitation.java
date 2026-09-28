package net.camacraft.camafy.weather;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;

/**
 * What falls from a weather cell where it rains. Vanilla decides rain or snow per position from
 * the biome's temperature ({@link Biome#getPrecipitationAt}); a cell can keep that rule or force
 * one kind.
 */
public enum Precipitation {
    /** Vanilla's rule: rain, snow where it is cold enough, nothing in biomes without precipitation. */
    BIOME,
    /** Always rain, even in cold or dry biomes (acid rain, a monsoon). */
    RAIN,
    /**
     * Always snow (a blizzard). Snow also settles and water freezes under the cell in biomes too
     * warm for vanilla snow.
     */
    SNOW,
    /** Nothing falls (a sandstorm, a heatwave, fog). */
    NONE;

    /** This rule resolved at a position: {@link #RAIN}, {@link #SNOW} or {@link #NONE}. */
    public Precipitation resolve(Biome biome, BlockPos pos) {
        if (this != BIOME) return this;
        return switch (biome.getPrecipitationAt(pos)) {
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
