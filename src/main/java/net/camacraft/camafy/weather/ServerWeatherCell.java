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

    void setStrength(float strength);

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
