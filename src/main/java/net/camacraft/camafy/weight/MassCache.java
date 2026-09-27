package net.camacraft.camafy.weight;

import com.google.common.collect.MapMaker;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.concurrent.ConcurrentMap;

/**
 * Per-entity weights, kept for {@code inventoryScanIntervalTicks} so inventories aren't rescanned
 * every time someone asks.
 *
 * <p>Keys are weak and compared by IDENTITY. WeightRS used a {@code WeakHashMap}, but
 * {@link Entity#equals} compares network ids, so in singleplayer the client and server copies of
 * one entity shared an entry (and a client-side answer, missing the inventory the client never
 * sees, could be served to the server), and a {@code WeakHashMap} isn't safe across those two
 * threads either. Guava's weak-keyed concurrent map fixes both.
 *
 * <p>An entry also goes stale the moment the entity's box changes size (a size mod such as Pehkui
 * resizing it, a baby growing up, a slime splitting), so a new size weighs right away instead of
 * up to a scan interval later. Crouching changes the box too, which only costs one recompute.
 */
final class MassCache {
    private MassCache() {}

    private record Entry(EntityMass mass, long computedAt, int generation, float width, float height) {}

    private static final ConcurrentMap<Entity, Entry> CACHE = new MapMaker().weakKeys().makeMap();

    /** Bumped on every invalidation, so a result computed across one is never trusted. */
    private static volatile int generation;

    static EntityMass get(Entity entity) {
        Level level = entity.level();
        if (level == null) return MassModel.compute(entity);
        long now = level.getGameTime();
        int gen = generation;
        float width = entity.getBbWidth(), height = entity.getBbHeight();
        Entry entry = CACHE.get(entity);
        if (entry != null && entry.generation == gen && now >= entry.computedAt
                && now - entry.computedAt < WeightConfig.settings().scanIntervalTicks
                && entry.width == width && entry.height == height) {
            return entry.mass;
        }
        EntityMass mass = MassModel.compute(entity);
        CACHE.put(entity, new Entry(mass, now, gen, width, height));
        return mass;
    }

    static void invalidate(Entity entity) {
        CACHE.remove(entity);
    }

    static synchronized void invalidateAll() {
        generation++;
        CACHE.clear();
    }
}
