package net.camacraft.camafy.weather;

import net.minecraft.server.level.ServerPlayer;

/**
 * What drinking a weather type's rain does ({@link WeatherType.Builder#rainDrink}). Thirst Was Taken lets a player
 * who looks straight up into the rain drink it, a sip about every half second; Camafy's Thirst bridge asks the
 * strongest cell at the player's head that has a drink of its own (server side). Without one the rain is water.
 * <pre>{@code
 * .rainDrink((player, cell, intensity) -> {
 *     player.addEffect(new MobEffectInstance(MobEffects.POISON, 60));  // acid: no water, and it burns
 *     return false;
 * })
 * }</pre>
 *
 * @since 0.1.36
 */
@FunctionalInterface
public interface RainDrink {
    /** The rain is water (the default). */
    RainDrink WATER = (player, cell, intensity) -> true;
    /** Nothing to drink: what falls isn't water. */
    RainDrink NOTHING = (player, cell, intensity) -> false;

    /**
     * One sip of {@code cell}'s rain at the player's head ({@code intensity}: the cell's there, 0 to 1). Returns
     * whether it was water, which Thirst Was Taken then adds as rain water; false adds nothing, and whatever the
     * sip does instead is done here.
     */
    boolean sip(ServerPlayer player, WeatherCell cell, float intensity);
}
