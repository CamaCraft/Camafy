package net.camacraft.camafy.client.weather.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;

/**
 * Distant Horizons' fog on its LODs, thinned for a moment by whoever shows the world from where there is no air between
 * (Space Events' view from high over a VS Genesis planet: Genesis turns the fog's colour to the black of space there, and
 * Distant Horizons' distance fog painted the far land with it). Does nothing until someone calls {@link #thin}; a value
 * lasts half a second, so it has to be set every frame it is meant and nothing has to be undone.
 *
 * <p>No Distant Horizons type is named here ({@link LodFogImpl} has them): without the mod this is a number nobody reads.</p>
 *
 * @since 0.1.166
 */
public final class LodFog {
    private static final long LASTS_NANOS = 500_000_000L;
    private static volatile float thin;
    private static volatile long setAt;
    private static volatile boolean bound, failed;
    static volatile long thinned;

    private LodFog() {
    }

    /** How much of the LODs' fog is taken away from now on, for half a second: 0 none of it, 1 all. */
    public static void thin(float amount) {
        thin = Math.max(0F, Math.min(1F, amount));
        setAt = System.nanoTime();
        if (!bound && !failed && thin > 0F) bind();
    }

    /** What is in force now. */
    public static float thinNow() {
        return System.nanoTime() - setAt > LASTS_NANOS ? 0F : thin;
    }

    /** Frames whose fog was thinned (for the harness). */
    public static long thinnedFrames() {
        return thinned;
    }

    private static synchronized void bind() {
        if (bound || failed) return;
        if (!ModPresence.isLoaded("distanthorizons")) {
            failed = true;
            return;
        }
        try {
            LodFogImpl.bind();
            bound = true;
        } catch (Throwable t) {
            failed = true;
            Camafy.LOGGER.warn("[camafy] Distant Horizons' fog can't be thinned (its API isn't usable): {}", t.toString());
        }
    }
}
