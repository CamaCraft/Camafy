package net.camacraft.camafy.season;

/**
 * Where a world is in its year: {@code position} ticks into a year of {@code yearTicks} (the running day time, so a
 * year is whole days of 24000 day-time ticks, and {@code /time add} or a night slept moves it as it moves the day).
 *
 * @since 0.1.59
 */
public record SeasonState(long yearTicks, long position) {
    /** How far through the year, 0 (the first tick of early spring) to just under 1. */
    public double fraction() {
        return yearTicks <= 0 ? 0D : (double) Math.floorMod(position, yearTicks) / yearTicks;
    }

    public Season.SubSeason subSeason() {
        return Season.SubSeason.byIndex((int) Math.min(11, (long) (fraction() * 12D)));
    }

    public Season season() {
        return subSeason().season();
    }

    public Season.Tropical tropical() {
        return subSeason().tropical();
    }

    /** The year's length in days of 24000 ticks. */
    public double yearDays() {
        return yearTicks / 24000D;
    }

    /** The day of the year, from 0. */
    public int dayOfYear() {
        return (int) (Math.floorMod(position, yearTicks) / 24000L);
    }

    /** How far through the current sub-season, 0 to just under 1 (for anything that eases in and out of a season). */
    public double subSeasonProgress() {
        double twelfths = fraction() * 12D;
        return twelfths - Math.floor(twelfths);
    }

    /**
     * How deep into winter, 0 outside it to 1 at mid-winter's middle and back (a smooth curve over the year, never
     * negative): for a weather's odds that should rise and fall with the cold instead of stepping by sub-season.
     */
    public double winterDepth() {
        // mid-winter's middle is 10.5 twelfths into the year; a cosine bump over the six months round it
        double phase = (fraction() * 12D - 10.5D) / 12D * (Math.PI * 2D);
        return Math.max(0D, Math.cos(phase));
    }

    /** As {@link #winterDepth()}, for mid-summer (4.5 twelfths in). */
    public double summerDepth() {
        double phase = (fraction() * 12D - 4.5D) / 12D * (Math.PI * 2D);
        return Math.max(0D, Math.cos(phase));
    }
}
