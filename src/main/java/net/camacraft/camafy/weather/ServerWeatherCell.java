package net.camacraft.camafy.weather;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * A live cell on the server, with its controls. Changes are saved with the level and sent to the
 * players near the cell on the next tick. Server thread only.
 */
public interface ServerWeatherCell extends WeatherCell {
    ServerLevel level();

    @Override
    WeatherType type();

    /** Ticks left before the cell ends on its own ({@code -1}: until ended). Counts only while {@code doWeatherCycle} is on. */
    int remaining();

    void setRemaining(int ticks);

    /** Ends the cell: it fades out over the type's fade-out time, then is removed. */
    void end();

    /** Ends and removes the cell at once, without a fade. */
    void remove();

    /** Moves the centre (a jump: clients snap to it). */
    void moveTo(double x, double z);

    /** Sets the drift, blocks per tick. */
    void setVelocity(double vx, double vz);

    void setRadius(double radius);

    /**
     * Sets how the radius changes each tick, blocks per tick (0 stops it). Clients step it too, so a
     * growing or shrinking cell needs no resend until the rate changes. The radius never goes below 1.
     *
     * @since 0.1.16
     */
    void setRadiusRate(double blocksPerTick);

    /**
     * Whether Camafy leaves the cell's drift alone: a locked cell is never re-aimed along the wind
     * ({@link WeatherType.Drift#WITH_WIND}), so a mod that moves several cells as one (a storm and
     * the rain around it) keeps them together by setting their velocities itself. Saved with the cell.
     *
     * @since 0.1.16
     */
    boolean isDriftLocked();

    void setDriftLocked(boolean locked);

    void setStrength(float strength);

    /**
     * Moves the strength to {@code target} by {@code perTick} a tick, on the server and every client alike (one update,
     * as a radius rate): a stage change that takes seconds costs no more traffic than one that happens at once. A
     * {@code perTick} of 0 sets it now; {@link #setStrength} cancels a ramp under way. A ramp finishes while
     * {@code doWeatherCycle} is off, as the fade envelope does.
     *
     * @since 0.1.60
     */
    void setStrengthTarget(float target, float perTick);

    /** Sets the fade envelope directly (1: at full intensity now). */
    void setFade(float fade);

    /**
     * The type's extra data, writable. Call {@link #markChanged()} after changing it so the change
     * is saved and synced.
     */
    @Override
    CompoundTag data();

    /** Says the cell changed in a way clients can't predict (data, or anything set directly). */
    void markChanged();
}
