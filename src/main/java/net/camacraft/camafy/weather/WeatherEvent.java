package net.camacraft.camafy.weather;

import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Weather changes, posted on {@code MinecraftForge.EVENT_BUS} on the server thread.
 * <ul>
 *   <li>{@link CellStart}: a cell is about to start (cancel it to veto: a minigame arena, a season).</li>
 *   <li>{@link CellEnd}: a cell ended and starts fading out.</li>
 *   <li>{@link BackgroundChange}: vanilla's global weather changed (clear, rain, thunder).</li>
 * </ul>
 */
public abstract class WeatherEvent extends Event {
    /** Why a cell started or ended. */
    public enum Cause {
        /** Camafy's spawner (start). */
        NATURAL,
        /** {@code /weather} (start or end). */
        COMMAND,
        /** Another mod, through {@link Weathers} (start or end). */
        API,
        /** Its lifetime ran out (end). */
        EXPIRED,
        /** Players slept through the night under it (end). */
        SLEEP
    }

    private final ServerLevel level;

    protected WeatherEvent(ServerLevel level) {
        this.level = level;
    }

    public ServerLevel getLevel() {
        return level;
    }

    /**
     * A cell is about to start. Its position, radius, duration and data are set and can still be
     * changed through the cell; cancel to stop it.
     */
    @Cancelable
    public static class CellStart extends WeatherEvent {
        private final ServerWeatherCell cell;
        private final Cause cause;

        public CellStart(ServerLevel level, ServerWeatherCell cell, Cause cause) {
            super(level);
            this.cell = cell;
            this.cause = cause;
        }

        public ServerWeatherCell getCell() { return cell; }
        public Cause getCause() { return cause; }
    }

    /** A cell ended; it fades out over its type's fade-out time (or was removed at once). */
    public static class CellEnd extends WeatherEvent {
        private final ServerWeatherCell cell;
        private final Cause cause;

        public CellEnd(ServerLevel level, ServerWeatherCell cell, Cause cause) {
            super(level);
            this.cell = cell;
            this.cause = cause;
        }

        public ServerWeatherCell getCell() { return cell; }
        public Cause getCause() { return cause; }
    }

    /** Vanilla's global (background) weather changed in this dimension. */
    public static class BackgroundChange extends WeatherEvent {
        private final VanillaWeather from, to;

        public BackgroundChange(ServerLevel level, VanillaWeather from, VanillaWeather to) {
            super(level);
            this.from = from;
            this.to = to;
        }

        public VanillaWeather getFrom() { return from; }
        public VanillaWeather getTo() { return to; }
    }
}
