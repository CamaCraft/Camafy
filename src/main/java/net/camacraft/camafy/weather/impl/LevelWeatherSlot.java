package net.camacraft.camafy.weather.impl;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Camafy's weather state attached to one {@code Level} (by {@code LevelWeatherMixin}): the cells
 * the level knows (the server's live cells, or the client's synced ones) and the weather
 * <em>context</em>: the position vanilla's position-less weather getters ({@code getRainLevel},
 * {@code isRaining}, {@code isThundering}) answer for. On the server the context is the entity,
 * block or chunk being ticked; on the client it falls back to the camera.
 *
 * <p>Every field except {@link #source} is used only by the thread that owns the level (the server
 * thread, or the render thread for a client level), so none needs synchronising.
 */
public final class LevelWeatherSlot {
    /** The cells, or null before the level is set up. Published once per level. */
    public volatile @Nullable WeatherSource source;

    public @Nullable Entity ctxEntity;
    public boolean ctxHasPos;
    public double ctxX, ctxY, ctxZ;

    /** Saved context while {@code isRainingAt} evaluates at its own position. */
    boolean pushed;
    @Nullable Entity savedEntity;
    boolean savedHasPos;
    double savedX, savedY, savedZ;

    /** While positive, the weather getters answer with sky darkening instead of rain (client sky, fog, light, sun). */
    public int darkDepth;

    /** While positive, the weather getters ignore cells (the background weather). */
    public int bypassDepth;

    /**
     * Client: the next {@code getRainLevel} answers 0, once. Set just before vanilla's rain sheet reads
     * its level, when Camafy has drawn the rain per position itself.
     */
    public boolean suppressRainOnce;

    /** Scratch: the resolved query position. */
    double qx, qy, qz;

    public void clearContext() {
        ctxEntity = null;
        ctxHasPos = false;
        pushed = false;
        savedEntity = null;
    }

    public void setPos(double x, double y, double z) {
        ctxEntity = null;
        ctxHasPos = true;
        ctxX = x;
        ctxY = y;
        ctxZ = z;
    }

    void push() {
        pushed = true;
        savedEntity = ctxEntity;
        savedHasPos = ctxHasPos;
        savedX = ctxX;
        savedY = ctxY;
        savedZ = ctxZ;
    }

    void pop() {
        if (!pushed) return;
        pushed = false;
        ctxEntity = savedEntity;
        ctxHasPos = savedHasPos;
        ctxX = savedX;
        ctxY = savedY;
        ctxZ = savedZ;
        savedEntity = null;
    }
}
