package net.camacraft.camafy.weather;

import net.minecraft.server.level.ServerLevel;

/**
 * Runs for each cell of a type every server tick, after Camafy has moved and aged it: for weather
 * that acts on the world rather than on entities (spawning hail items, scorching grass, keeping a
 * mirage's state in {@link ServerWeatherCell#data()}). Runs while the cell fades out too
 * ({@link ServerWeatherCell#ending()}).
 */
@FunctionalInterface
public interface CellTicker {
    void tick(ServerLevel level, ServerWeatherCell cell);
}
