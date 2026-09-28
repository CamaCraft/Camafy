package net.camacraft.camafy.weather;

/**
 * Which entities a weather type's wind pushes, and how hard: Camafy's built-in wind effect. Inside
 * a cell of a type with wind effects, each tick an entity's velocity gains
 * {@code wind × coefficient × intensity} (wind in blocks per tick from {@link Wind#at}, intensity the
 * cell's at the entity). With linear drag that is exactly what moving air does: vanilla already
 * pulls a flying arrow toward still air by 1% of its speed per tick, and wind moves the target
 * of that pull. So the coefficient is the entity's drag per tick, and {@link #vanillaDrag()} uses
 * vanilla's own values.
 *
 * <p>Each entity is pushed on the side that simulates it: projectiles and items on both (clients
 * predict them between server updates), boats and mounts by whoever controls them (the rider's
 * client, else the server), the local player on the client. Entities another mod has claimed
 * {@code MOTION} for ({@code physics.PhysicsOwnership}) are left alone, as are spectators and
 * flying creative players. Where cells of several types with wind effects overlap, each entity is
 * pushed once, by the strongest.
 */
public record WindEffects(float projectiles, float items, float boats, float players, float mobs) {
    public static final WindEffects NONE = new WindEffects(0, 0, 0, 0, 0);

    /**
     * Vanilla's own drag per tick: projectiles 0.01 (arrows keep 99% of their speed per tick in air),
     * items 0.02, boats 0.1 (a boat on water), players and mobs 0.09 (horizontal air drag).
     */
    public static WindEffects vanillaDrag() {
        return new WindEffects(0.01F, 0.02F, 0.1F, 0.09F, 0.09F);
    }

    /** Only projectiles (arrows, tridents, snowballs, thrown potions, fireworks). */
    public static WindEffects projectilesOnly(float coefficient) {
        return new WindEffects(coefficient, 0, 0, 0, 0);
    }

    /** Every coefficient times {@code factor}. */
    public WindEffects scaled(float factor) {
        return new WindEffects(projectiles * factor, items * factor, boats * factor, players * factor, mobs * factor);
    }

    public WindEffects withProjectiles(float c) { return new WindEffects(c, items, boats, players, mobs); }
    public WindEffects withItems(float c) { return new WindEffects(projectiles, c, boats, players, mobs); }
    public WindEffects withBoats(float c) { return new WindEffects(projectiles, items, c, players, mobs); }
    public WindEffects withPlayers(float c) { return new WindEffects(projectiles, items, boats, c, mobs); }
    public WindEffects withMobs(float c) { return new WindEffects(projectiles, items, boats, players, c); }

    public boolean any() {
        return projectiles > 0 || items > 0 || boats > 0 || players > 0 || mobs > 0;
    }
}
