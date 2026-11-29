package net.camacraft.camafy.physics;

import net.camacraft.camafy.compat.smoothmovement.SmoothMovementStretch;
import net.minecraft.world.entity.Entity;

/**
 * How many ticks' worth of movement a body made in this server tick (0.1.134): 1 in the game as it is. A mod that
 * stretches ticks on a lagging server (Smooth Movement 3.x moves mobs, items, minecarts, falling blocks and orbs by its
 * slowness factor and ticks projectiles again) makes a body cover more ground between two server ticks than its
 * velocity says; a mod that works a body's speed out from where it was a tick ago divides by this to get the body's
 * real speed:
 * <pre>{@code
 * Vec3 mps = entity.position().subtract(before).scale(20.0 / TickStretch.of(entity));
 * }</pre>
 * {@code deltaMovement} is the real velocity already and needs nothing.
 *
 * <p>Made for hot paths (every moving body every tick): the numbers are set once a server tick by Camafy's patch
 * {@code smooth_movement_tick_rate} (the tail of Smooth Movement's own tick hook); {@link #of} reads static fields and
 * never reflects, looks up or allocates. Without such a mod, with that patch off, or while the server keeps its pace it
 * is one field read and answers 1; on a client and for players (no such mod moves them) it answers 1. Server thread.
 */
public final class TickStretch {
    private TickStretch() {
    }

    /** Whether any body is stretched in this server tick (a cheaper first question than {@link #of} for a loop). */
    public static boolean active() {
        return SmoothMovementStretch.active();
    }

    /** The ticks' worth of movement {@code entity} made in this server tick (1 or more). */
    public static double of(Entity entity) {
        return SmoothMovementStretch.of(entity);
    }
}
