package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.level.ServerLevel;

/**
 * Two fixes to VS Genesis 0.7's clock (mixins {@code mixin.genesis}, applied only with Genesis 0.7.x by
 * {@code CamafyMixinPlugin}; each has its own switch in {@code camafy-common.toml} {@code [genesis]}).
 *
 * <p><b>The sky past 2^24 ticks</b> ({@code genesis.preciseSkyClock}). Genesis' clock is the game time plus an offset
 * that {@code /time} moves, and its orbits turn by {@code (double) ((float) ticks + partialTick)}: through a float, which
 * holds whole ticks only to 2^24 (about 700 days of its clock) and 256-tick steps at 2^31. Past the first, the sun, moon
 * and planets moved a tick at a time instead of every frame; after the owner's {@code /time add 10000d} a few times
 * (2.4 billion ticks) the whole sky stood still for 13 seconds and then jumped four degrees. Here the turn is worked out
 * in doubles from the long tick, and only its fraction of a turn is used, so it is as smooth at any clock.</p>
 *
 * <p><b>{@code /time add}'s answer</b> ({@code genesis.timeCommandShowsTimeOfDay}). Genesis makes the time command's day
 * time its whole clock, cut to {@code Integer.MAX_VALUE}: past it every {@code /time add} said "Set the time to
 * 2147483647". The command (and {@code /time query daytime}) answers the time of day again, as vanilla does: the day
 * time Genesis gives the level ({@code Level.getDayTime}, its sun's own time of day) within its day.</p>
 *
 * @since 0.1.36
 */
public final class GenesisSkyClock {
    private GenesisSkyClock() {
    }

    /** {@code genesis.preciseSkyClock}. */
    public static boolean precise() {
        return CamafyConfig.genesisPreciseSkyClock();
    }

    /** {@code genesis.timeCommandShowsTimeOfDay}. */
    public static boolean timeCommandShowsTimeOfDay() {
        return CamafyConfig.genesisTimeCommandShowsTimeOfDay();
    }

    /**
     * {@code 2 pi} times the turns made in {@code period} ticks by tick {@code ticks + partialTick}, reduced to one turn
     * first ({@code sign} -1 for a spin the other way). Genesis' own value up to the float it went through.
     */
    public static double angle(long ticks, float partialTick, double period, double sign) {
        if (period < 0D) return angle(ticks, partialTick, -period, -sign);
        if (!(period > 0D) || Double.isInfinite(period)) return sign * (Math.PI * 2D) * ((double) ticks + partialTick) / period;
        // whole periods first, in long arithmetic where the period is a whole number of ticks, then the fraction
        double turns;
        long whole = (long) period;
        if (whole == period && whole > 0L) {
            turns = (Math.floorMod(ticks, whole) + (double) partialTick) / period;
        } else {
            double t = (double) ticks / period;
            turns = (t - Math.floor(t)) + partialTick / period;
        }
        turns -= Math.floor(turns);
        return sign * (Math.PI * 2D) * turns;
    }

    /** The time of day the time command answers: the level's day time within its day, as vanilla's does. */
    public static int timeOfDay(ServerLevel level) {
        return (int) Math.floorMod(level.getDayTime(), 24000L);
    }
}
