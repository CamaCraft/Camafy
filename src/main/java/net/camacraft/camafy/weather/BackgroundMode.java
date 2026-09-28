package net.camacraft.camafy.weather;

/**
 * What vanilla's global weather cycle does while weather cells exist. Set it with
 * {@link Weathers#setBackgroundMode}; a weather mod usually does so from its config.
 */
public enum BackgroundMode {
    /**
     * Vanilla's clear/rain/thunder cycle runs as usual and is the weather wherever no cell is. Cells
     * replace it (or add to it) where they are. The default.
     */
    VANILLA,
    /**
     * Vanilla's cycle never starts rain or a thunderstorm on its own: all natural weather comes from
     * cells. {@code /weather rain|thunder [duration]} still sets the global weather for its duration
     * (an admin override), {@code /weather clear} still clears it, sleeping still ends it, and the
     * {@code doWeatherCycle} gamerule still freezes everything. Global rain that was falling when
     * the server started in this mode is cleared once.
     */
    OFF
}
