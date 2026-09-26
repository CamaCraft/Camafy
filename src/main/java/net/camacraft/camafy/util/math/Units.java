package net.camacraft.camafy.util.math;

/**
 * Unit conversions. Minecraft moves entities in blocks per tick; physics and the weight
 * system work in metres per second, kilograms and newtons, with one block = one metre.
 */
public final class Units {
    public static final double TICKS_PER_SECOND = 20.0;
    /** Blocks per tick to metres per second. */
    public static final double MPS_PER_BPT = TICKS_PER_SECOND;
    /** Standard gravity, m/s². */
    public static final double STANDARD_GRAVITY = 9.81;

    private Units() {}

    public static double bptToMps(double blocksPerTick) {
        return blocksPerTick * MPS_PER_BPT;
    }

    public static double mpsToBpt(double metresPerSecond) {
        return metresPerSecond / MPS_PER_BPT;
    }

    public static double ticksToSeconds(double ticks) {
        return ticks / TICKS_PER_SECOND;
    }

    public static double secondsToTicks(double seconds) {
        return seconds * TICKS_PER_SECOND;
    }
}
