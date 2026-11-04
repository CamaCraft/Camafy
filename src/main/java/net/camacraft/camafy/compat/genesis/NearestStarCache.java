package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.Registry;

import javax.annotation.Nullable;
import java.util.concurrent.atomic.LongAdder;

/**
 * VS Genesis 0.7's nearest star per planet and tick ({@code genesis.cacheNearestStar} in camafy-common.toml, on;
 * {@code -Dcamafy.genesisNearestStarCache=false} for a run; mixin {@code genesis.CelestialNearestStarCacheMixin}).
 *
 * <p>Genesis replaces every level's {@code getTimeOfDay} with its own, which works the hour out from where the sun stands
 * over the planet. Each call asks {@code Celestial.getNearestStar(time, partial, registry)}, which streams the whole
 * celestial registry, works out every body's position at that time (a vector each), pairs each with its distance (a
 * pair and a boxed double each), takes the minimum and wraps it in an Optional. The sky, the lightmap, the fog, the
 * clouds and several renderers ask for the time of day dozens of times a frame: in the owner's main-pack recording of
 * 2026-11-04 that search was about 5% of everything the game allocated. Which star is nearest cannot change within a
 * game tick (the bodies move with the tick), so the answer is kept per planet, registry and tick and the search runs
 * once a tick instead of dozens of times a frame. Nothing is approximated: a new tick, another registry (another
 * world), or a body added to the registry ({@code /planet star} grows it) means a fresh search.
 *
 * <p>Per thread (the render and server threads each ask for their own tick; chunk workers ask too), four slots, no
 * locks and nothing allocated on a hit.
 *
 * @since 0.1.73
 */
public final class NearestStarCache {
    private static final int SLOTS = 4;
    private static final ThreadLocal<Slot[]> LOCAL = ThreadLocal.withInitial(() -> {
        Slot[] slots = new Slot[SLOTS];
        for (int i = 0; i < SLOTS; i++) slots[i] = new Slot();
        return slots;
    });
    private static final LongAdder HITS = new LongAdder(), MISSES = new LongAdder();
    private static final boolean PROPERTY_OFF = "false".equals(System.getProperty("camafy.genesisNearestStarCache"));

    private NearestStarCache() {
    }

    /** Whether the cache is in use (the config switch, unless the system property turned it off for the run). */
    public static boolean enabled() {
        return !PROPERTY_OFF && CamafyConfig.genesisNearestStarCache();
    }

    /** The star remembered for the celestial, registry and tick on this thread, or null. */
    @Nullable
    public static Object get(Object celestial, Registry<?> registry, long time) {
        int size = registry.size();
        for (Slot s : LOCAL.get()) {
            if (s.celestial == celestial && s.registry == registry && s.time == time && s.size == size) {
                s.used = ++USE_CLOCK;
                HITS.increment();
                return s.star;
            }
        }
        MISSES.increment();
        return null;
    }

    private static long USE_CLOCK;

    /** Remembers the star Genesis found for the celestial, registry and tick on this thread. */
    public static void put(Object celestial, Registry<?> registry, long time, Object star) {
        Slot[] slots = LOCAL.get();
        Slot pick = null;
        for (Slot s : slots) {
            if (s.celestial == celestial) {
                pick = s;
                break;
            }
            if (pick == null || s.used < pick.used) pick = s;
        }
        pick.celestial = celestial;
        pick.registry = registry;
        pick.time = time;
        pick.size = registry.size();
        pick.star = star;
        pick.used = ++USE_CLOCK;
    }

    /** Answers given from the cache since the client started. */
    public static long hits() {
        return HITS.sum();
    }

    /** Searches Genesis ran since the client started (with the cache on). */
    public static long misses() {
        return MISSES.sum();
    }

    private static final class Slot {
        @Nullable
        Object celestial, registry, star;
        long time;
        int size;
        long used;
    }
}
