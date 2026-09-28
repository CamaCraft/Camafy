package net.camacraft.camafy.weather;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * What a weather type does to entities inside its cells, on the server: hail and acid rain damage,
 * blizzard freezing, heatwave hunger, smog blindness. Called every {@code interval} ticks for each
 * entity of the registered class inside a cell of the type. An entity inside several cells of one
 * type is called once, for the cell strongest at its position. Use {@link Shelter} to spare
 * entities under a roof.
 */
@FunctionalInterface
public interface EntityEffect<E extends Entity> {
    /**
     * @param intensity the cell's intensity at the entity (fade × strength × edge falloff), above 0
     */
    void apply(ServerLevel level, E entity, ServerWeatherCell cell, float intensity);
}
