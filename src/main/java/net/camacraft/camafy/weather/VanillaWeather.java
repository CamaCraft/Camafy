package net.camacraft.camafy.weather;

import net.minecraft.world.level.Level;

/** Vanilla's global weather states: the background weather wherever no cell is. */
public enum VanillaWeather {
    CLEAR, RAIN, THUNDER;

    /**
     * The background weather of {@code level}: vanilla's own global rain and thunder, with no
     * weather cell counted.
     */
    public static VanillaWeather of(Level level) {
        return Weathers.withoutContext(level, () -> level.isThundering() ? THUNDER : level.isRaining() ? RAIN : CLEAR);
    }
}
