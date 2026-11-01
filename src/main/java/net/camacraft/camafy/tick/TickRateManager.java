package net.camacraft.camafy.tick;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * 1.20.3's {@code net.minecraft.world.TickRateManager}, ported as it is: the rate the game runs at, whether its
 * clockwork is frozen, and how many ticks of a step are still to run. The server has one ({@link
 * ServerTickRateManager}, on {@code MinecraftServer}) and every client level has one; {@link TickRates} finds them.
 *
 * <p>What "frozen" means is 1.20.3's: {@link #runsNormally()} false stops the day, the weather, scheduled, random and
 * chunk ticks, block entities, block events, raids, the dragon fight, mob spawning and every entity that is not a
 * player or ridden by one ({@link #isEntityFrozen}); players move, act, chat and command, chunks load, the world saves.
 *
 * @since 0.1.57
 */
public class TickRateManager {
    public static final float MIN_TICKRATE = 1.0F;
    static final long NANOSECONDS_PER_SECOND = 1_000_000_000L;
    static final long NANOSECONDS_PER_MILLISECOND = 1_000_000L;
    static final long MILLISECONDS_PER_SECOND = 1000L;

    protected float tickrate = 20.0F;
    protected long nanosecondsPerTick = NANOSECONDS_PER_SECOND / 20L;
    protected int frozenTicksToRun = 0;
    protected boolean runGameElements = true;
    protected boolean isFrozen = false;

    public void setTickRate(float rate) {
        this.tickrate = Math.max(rate, MIN_TICKRATE);
        this.nanosecondsPerTick = (long) ((double) NANOSECONDS_PER_SECOND / (double) this.tickrate);
    }

    public float tickrate() {
        return tickrate;
    }

    public float millisecondsPerTick() {
        return (float) nanosecondsPerTick / (float) NANOSECONDS_PER_MILLISECOND;
    }

    public long nanosecondsPerTick() {
        return nanosecondsPerTick;
    }

    /** Whether this tick's game elements run: not frozen, or a step is running. Set once a tick by {@link #tick()}. */
    public boolean runsNormally() {
        return runGameElements;
    }

    public boolean isSteppingForward() {
        return frozenTicksToRun > 0;
    }

    public void setFrozenTicksToRun(int ticks) {
        frozenTicksToRun = ticks;
    }

    public int frozenTicksToRun() {
        return frozenTicksToRun;
    }

    public void setFrozen(boolean frozen) {
        isFrozen = frozen;
    }

    public boolean isFrozen() {
        return isFrozen;
    }

    /** Once at the start of every tick (the server's, or the client's when it isn't paused). */
    public void tick() {
        runGameElements = !isFrozen || frozenTicksToRun > 0;
        if (frozenTicksToRun > 0) --frozenTicksToRun;
    }

    /** Frozen entities stand still: everything but players and what players ride, while the game doesn't run normally. */
    public boolean isEntityFrozen(Entity entity) {
        return !runsNormally() && !(entity instanceof Player) && countPlayerPassengers(entity) <= 0;
    }

    /** 1.20.3's {@code Entity.countPlayerPassengers}: the players riding the entity, directly or on another passenger. */
    public static int countPlayerPassengers(Entity entity) {
        int n = 0;
        for (Entity passenger : entity.getIndirectPassengers()) {
            if (passenger instanceof Player) n++;
        }
        return n;
    }
}
