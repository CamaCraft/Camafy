package net.camacraft.camafy.compat.vs.impl;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.core.api.util.functions.DoubleTernaryConsumer;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A Valkyrien Skies 2.4.11 server stall ({@code valkyrienSkies.shipyardReadsDontLoad}): VS's world-to-ship checks
 * ({@code VSGameUtilsKt.transformToNearbyShipsAndWorld}, used by its fire, lava, explosion, ladder, bee, villager and
 * path-finding mixins) take a world position into every ship within a few blocks and read blocks there, in the
 * shipyard. Next to a ship that lands in shipyard chunks with none of the ship's blocks; those aren't loaded, so the
 * read loaded (generated, the first time) an empty chunk on the server thread and waited for it, and with nothing
 * holding it the chunk unloaded again. A fire burning beside a ship did it on every one of its ticks: the owner's
 * server profile of 2026-10-03 spent all its chunk waits there (1.0 s in 66 s, ticks of 150 to 230 ms).
 *
 * <p>The same happened, and was likelier, with a ship VS had unloaded: VS loads ships within {@code shipLoadDistance}
 * (128 blocks) of a player and unloads them past {@code shipUnloadDistance} (196), while fire ticks within the
 * simulation distance (the owner's 14 chunks, 224 blocks), so a fire beside a ship 200 blocks away read that ship's
 * chunk back from disk on every fire tick, for nothing: an unloaded ship has no physics and isn't drawn.</p>
 *
 * <p>While VS's callback runs ({@link #wrap}), a full-status load of a shipyard chunk that isn't loaded and either
 * holds none of a ship's blocks (not in its ship's active chunks, or no ship's at all) or belongs to a ship VS has
 * unloaded is answered with an empty chunk instead ({@code ServerChunkCacheShipyardMixin}): the air a check from the
 * world would find there, without the load. A loaded ship's chunk loads as before, and nothing outside VS's callback
 * is touched. Server thread only.</p>
 */
public final class ShipyardChunkGuard {

    /** How deep the current thread is in VS's world-to-ship callbacks. */
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
    /**
     * How many of VS's callbacks are running on any thread right now. {@link #inShipCheck} is asked on every chunk
     * lookup of the server thread (each block read through the level), and a thread-local read there was 1.5% of the
     * owner's server thread (main pack profile 2026-10-05, 1,479 entities); this plain counter, almost always 0, lets
     * that read be skipped.
     */
    private static final java.util.concurrent.atomic.AtomicInteger ACTIVE = new java.util.concurrent.atomic.AtomicInteger();
    /** Empty chunks handed out, per level, by chunk position (a few hundred at most, then forgotten). */
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<LevelChunk>> EMPTIES = new WeakHashMap<>();
    private static final int MAX_CACHED = 256;

    private static long servedEmpty;
    private static long loadedEmpty;
    /** Every load asked for inside VS's callbacks of a chunk that wasn't loaded, by kind (for the pack harness). */
    private static final Map<String, Long> KINDS = new java.util.TreeMap<>();
    private static final java.util.ArrayDeque<String> SAMPLES = new java.util.ArrayDeque<>();
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("Camafy");
    /** When each kind of load was last logged (at most once a minute per kind). */
    private static final Map<String, Long> LOGGED = new java.util.HashMap<>();

    private ShipyardChunkGuard() {
    }

    /** VS's callback, marked for its duration as a world-to-ship check (exceptions included). */
    @Nullable
    public static DoubleTernaryConsumer wrap(@Nullable DoubleTernaryConsumer callback) {
        if (callback == null) return null;
        return (x, y, z) -> {
            int[] depth = DEPTH.get();
            depth[0]++;
            ACTIVE.incrementAndGet();
            try {
                callback.accept(x, y, z);
            } finally {
                ACTIVE.decrementAndGet();
                depth[0]--;
            }
        };
    }

    /** Whether the current thread is inside one of VS's world-to-ship callbacks. */
    public static boolean inShipCheck() {
        return ACTIVE.get() > 0 && DEPTH.get()[0] > 0;
    }

    /**
     * An empty chunk to answer a full-status load of chunk ({@code chunkX}, {@code chunkZ}) with, when it's a shipyard
     * chunk none of whose blocks belong to a ship (so loading it could only give an empty chunk); null to load it as
     * usual. Asked only inside VS's callbacks, on the server thread, for a chunk that isn't loaded.
     */
    @Nullable
    public static LevelChunk emptyInstead(ServerLevel level, int chunkX, int chunkZ) {
        if (!VsTyped.chunkInShipyard(level, chunkX, chunkZ)) {
            note("world", chunkX, chunkZ, null);
            logLoad("world", chunkX, chunkZ, level);
            return null;
        }
        Ship ship = VsTyped.managingChunk(level, chunkX, chunkZ, true);
        if (ship != null && ship.getActiveChunksSet().contains(chunkX, chunkZ)) { // the ship's own blocks
            if (VsTyped.managingChunk(level, chunkX, chunkZ, false) != null) {
                note("loadedShipBlocks", chunkX, chunkZ, ship);
                logLoad("a loaded ship's", chunkX, chunkZ, level);
                return null; // a loaded ship's chunk: load it as VS would
            }
            // a ship VS has unloaded (no player within its unload distance): out of the world, not drawn, no
            // physics, so a check from the world can't reach it; its chunks aren't read back in for one
            note("unloadedShipBlocks", chunkX, chunkZ, ship);
        } else {
            note(ship == null ? "shipyardNoShip" : "shipyardEmpty", chunkX, chunkZ, ship);
        }
        if (!CamafyConfig.shipyardReadsDontLoad()) {
            loadedEmpty++;
            logLoad(ship == null ? "an unclaimed shipyard" : "an unloaded or empty shipyard", chunkX, chunkZ, level);
            return null;
        }
        servedEmpty++;
        Long2ObjectOpenHashMap<LevelChunk> cache = EMPTIES.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
        long key = ChunkPos.asLong(chunkX, chunkZ);
        LevelChunk empty = cache.get(key);
        if (empty == null) {
            if (cache.size() >= MAX_CACHED) cache.clear();
            // the biome the generated chunk would have had, from the generator (reading it loads nothing)
            Holder<Biome> biome = level.getUncachedNoiseBiome(QuartPos.fromBlock((chunkX << 4) + 8),
                    QuartPos.fromBlock(level.getSeaLevel()), QuartPos.fromBlock((chunkZ << 4) + 8));
            empty = new EmptyLevelChunk(level, new ChunkPos(chunkX, chunkZ), biome);
            cache.put(key, empty);
        }
        return empty;
    }

    /**
     * Says in the log, at most once a minute per kind, that one of VS's checks made the server thread load a chunk
     * (the stall the owner's profile showed), so a log tells which kind it was.
     */
    private static void logLoad(String kind, int chunkX, int chunkZ, ServerLevel level) {
        long now = System.currentTimeMillis();
        Long last = LOGGED.get(kind);
        if (last != null && now - last < 60_000L) return;
        LOGGED.put(kind, now);
        LOGGER.info("[Camafy] a Valkyrien Skies world-to-ship check (fire, lava, explosion, a mob's path...) made the server load {} "
                + "chunk {},{} in {} and wait for it (logged once a minute per kind)", kind, chunkX, chunkZ, level.dimension().location());
    }

    private static void note(String kind, int chunkX, int chunkZ, @Nullable Ship ship) {
        KINDS.merge(kind, 1L, Long::sum);
        String sample = kind + " " + chunkX + "," + chunkZ + (ship == null ? "" : " ship " + ship.getId() + " scale "
                + ship.getTransform().getShipToWorldScaling().x() + " active " + ship.getActiveChunksSet().getSize());
        if (SAMPLES.size() >= 24) SAMPLES.removeFirst();
        SAMPLES.addLast(sample);
    }

    /** The loads asked for inside VS's callbacks of chunks that weren't loaded, by kind, and the last few (for the pack harness). */
    public static String diagnostics() {
        return KINDS + " last " + SAMPLES;
    }

    /** How many shipyard chunk loads were answered with an empty chunk instead (for the pack harness). */
    public static long servedEmpty() {
        return servedEmpty;
    }

    /** How many such loads went ahead because {@code shipyardReadsDontLoad} is off (for the pack harness). */
    public static long loadedEmpty() {
        return loadedEmpty;
    }
}
