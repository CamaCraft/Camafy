package net.camacraft.camafy.client.vs;

import io.netty.util.collection.LongObjectMap;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.multiplayer.ClientChunkCache;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * A fix for Valkyrien Skies 2.4.11 on the client ({@code valkyrienSkies.fastShipChunkLookups}, mixin
 * {@code ClientChunkCacheShipChunksMixin}, VS 2.4.11 only).
 *
 * <p>VS keeps the client's ship chunks in a netty {@code LongObjectHashMap} it adds to {@code ClientChunkCache}
 * ({@code vs$shipChunks}) and looks every client {@code getChunk} up there first. Netty hashes a long key as
 * {@code (int) (key ^ key >>> 32)}, which for a chunk key is {@code x ^ z}, and probes linearly: a ship's chunks (a small
 * rectangle at aligned shipyard coordinates) hash to a handful of slots and pile up in long runs, and a lookup of an
 * ordinary world chunk, which is a miss, walks through any run it lands in. In the owner's world (138 ship chunks in
 * 512 slots, a run of 70) a world chunk lookup probed 29 slots on average and a client {@code getChunk} cost 77 ns;
 * it is called for every block a light engine, Flywheel's light collection or a renderer reads, and it was the
 * largest single cost on the render thread and on Flywheel's workers in the owner's profile.
 *
 * <p>The fix wraps VS's map without changing what it holds: {@link Bounded} remembers the box of chunk coordinates of
 * every key VS ever put there (ships live in the shipyard, millions of blocks out) and answers a lookup outside it
 * with "no ship chunk" at once, as the map would have after probing; a lookup inside it, and everything else, goes to
 * VS's map. Off: VS's own map, untouched.
 */
public final class ShipChunkLookups {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final String FIELD = "vs$shipChunks";
    private static boolean warned;

    private ShipChunkLookups() {
    }

    /** Wraps VS's ship chunk map in a freshly built client chunk cache (from {@code ClientChunkCacheShipChunksMixin}). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void install(ClientChunkCache cache) {
        if (!CamafyClientConfig.fastShipChunkLookups()) return;
        try {
            Field field = find(cache.getClass());
            if (field == null) {
                warnOnce("Camafy: Valkyrien Skies' client ship chunk map ({}) isn't there; its lookups are left as they are", FIELD);
                return;
            }
            Object map = field.get(cache);
            if (map instanceof Bounded || !(map instanceof LongObjectMap)) return;
            field.set(cache, new Bounded((LongObjectMap) map));
        } catch (ReflectiveOperationException | RuntimeException e) {
            warnOnce("Camafy: couldn't wrap Valkyrien Skies' client ship chunk map ({}); its lookups are left as they are", e.toString());
        }
    }

    private static Field find(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(FIELD) && LongObjectMap.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        return null;
    }

    private static void warnOnce(String message, Object arg) {
        if (warned) return;
        warned = true;
        LOGGER.warn(message, arg);
    }

    /**
     * VS's map behind a bounding box of the chunk coordinates ever put in it. Written by VS on the render thread (chunk
     * packets), read from any thread, as VS's map itself is; the box only ever grows (a chunk dropped from the map can
     * leave it wider than needed, never narrower), and it is widened before the key goes into the map.
     */
    static final class Bounded<V> implements LongObjectMap<V> {
        private final LongObjectMap<V> map;
        private volatile int minX = Integer.MAX_VALUE;
        private volatile int maxX = Integer.MIN_VALUE;
        private volatile int minZ = Integer.MAX_VALUE;
        private volatile int maxZ = Integer.MIN_VALUE;

        Bounded(LongObjectMap<V> map) {
            this.map = map;
            for (long key : map.keySet()) widen(key);
        }

        /** Whether {@code key} (a {@code ChunkPos} long: x in the low half, z in the high) may be in the map. */
        private boolean mayHold(long key) {
            int x = (int) key;
            int z = (int) (key >>> 32);
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }

        private void widen(long key) {
            int x = (int) key;
            int z = (int) (key >>> 32);
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }

        @Override
        public V get(long key) {
            return mayHold(key) ? map.get(key) : null;
        }

        @Override
        public boolean containsKey(long key) {
            return mayHold(key) && map.containsKey(key);
        }

        @Override
        public V put(long key, V value) {
            widen(key);
            return map.put(key, value);
        }

        @Override
        public V remove(long key) {
            return mayHold(key) ? map.remove(key) : null;
        }

        @Override
        public Iterable<PrimitiveEntry<V>> entries() {
            return map.entries();
        }

        @Override
        public V get(Object key) {
            return key instanceof Long k ? get(k.longValue()) : null;
        }

        @Override
        public boolean containsKey(Object key) {
            return key instanceof Long k && containsKey(k.longValue());
        }

        @Override
        public V put(Long key, V value) {
            return put(key.longValue(), value);
        }

        @Override
        public V remove(Object key) {
            return key instanceof Long k ? remove(k.longValue()) : null;
        }

        @Override
        public void putAll(@NotNull Map<? extends Long, ? extends V> other) {
            for (Long key : other.keySet()) widen(key);
            map.putAll(other);
        }

        @Override
        public int size() {
            return map.size();
        }

        @Override
        public boolean isEmpty() {
            return map.isEmpty();
        }

        @Override
        public boolean containsValue(Object value) {
            return map.containsValue(value);
        }

        @Override
        public void clear() {
            map.clear();
        }

        @NotNull
        @Override
        public Set<Long> keySet() {
            return map.keySet();
        }

        @NotNull
        @Override
        public Collection<V> values() {
            return map.values();
        }

        @NotNull
        @Override
        public Set<Entry<Long, V>> entrySet() {
            return map.entrySet();
        }

        @Override
        public boolean equals(Object o) {
            return map.equals(o);
        }

        @Override
        public int hashCode() {
            return map.hashCode();
        }

        @Override
        public String toString() {
            return map.toString();
        }
    }
}
