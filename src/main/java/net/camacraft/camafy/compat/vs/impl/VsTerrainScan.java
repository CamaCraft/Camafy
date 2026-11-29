package net.camacraft.camafy.compat.vs.impl;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.camacraft.camafy.mixin.ChunkMapStatsAccessor;
import net.camacraft.camafy.mixin.DistanceManagerStatsAccessor;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Patch {@code vs_terrain_scan} (0.1.134): Valkyrien Skies 2.4.11 feeds the world's terrain to its physics from
 * {@code MixinServerLevel.postTick}, at the end of every world tick, by walking every chunk holder of the world's
 * chunk map ({@code ChunkMap.getChunks()}) and loading the chunks that are not in its terrain yet, have a ticket at
 * their own position and are ready to tick. Every other holder is looked at and passed over, every tick: a world that
 * holds many chunks, as one does while a pre-generator such as Chunky runs (thousands of chunks in hand at their
 * generation stages; 40,729 on a survival server the moment its watchdog stopped it), pays for all of them
 * each tick, for a test that only chunks with a ticket of their own can pass.
 *
 * <p>While the patch is on, the chunk map answers VS's walk alone with the holders of the chunks that have a ticket of
 * their own ({@link #ticketed}), the only ones VS's test can let through; vanilla's own walk and any other mod's get the
 * whole map as before. VS's walk is told apart by when it comes: the world is armed by a callback placed just before
 * VS's at the end of the world's tick and disarmed by one just after it (and at the start of every world tick); the
 * first {@code getChunks()} of the server thread while it is armed is VS's, and takes the arming ({@link #take}). VS then tests, loads and unloads
 * exactly as it did: the same chunks reach its terrain, in the same tick, and its unload half (the chunks it already
 * knows, kept 100 ticks after their ticket goes) is untouched. With {@code -Dcamafy.vsTerrainScanTrace=true} every
 * 200th walk of a world is also done VS's way and compared (a difference is a warning), every walk given the short
 * list is checked to come from VS's handler by its stack (one that doesn't is a warning), and a line every 30 s gives
 * the world's holders, the chunks with a ticket and the time the shorter list took.
 */
public final class VsTerrainScan {
    public static final String PATCH = "vs_terrain_scan";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final boolean TRACE = Boolean.getBoolean("camafy.vsTerrainScanTrace");
    private static final StackWalker WALKER = StackWalker.getInstance();
    private static volatile Boolean on;

    private static final Map<ChunkMap, Stats> STATS = new IdentityHashMap<>();
    private static final ThreadLocal<ChunkMap> ARMED = new ThreadLocal<>();

    private static final class Stats {
        long walks, nanos, holders, ticketed, checks, differences, strangers;
        long lastLog = System.currentTimeMillis();
    }

    private VsTerrainScan() {}

    public static boolean on() {
        Boolean b = on;
        if (b == null) on = b = Patches.isOn(PATCH);
        return b;
    }

    /** Just before VS's terrain handler at the end of a world's tick (server thread). */
    public static void arm(ChunkMap map) {
        if (on()) ARMED.set(map);
    }

    /** Just after VS's handler, and at the start of every world tick. */
    public static void disarm() {
        if (ARMED.get() != null) ARMED.remove();
    }

    /** Whether this {@code getChunks()} of {@code map} is VS's walk: the first one while its world is armed. */
    public static boolean take(ChunkMap map) {
        ChunkMap armed = ARMED.get();
        if (armed == null || armed != map) return false;
        ARMED.remove();
        if (TRACE && !askedByVs()) {
            STATS.computeIfAbsent(map, m -> new Stats()).strangers++;
            LOGGER.warn("[Camafy] vs terrain scan: a walk of the chunk map between the callbacks round VS's handler did not come from it",
                    new Throwable("the caller"));
        }
        return true;
    }

    /**
     * Whether the chunk map's {@code getChunks()} was called by VS 2.4.11's terrain handler ({@code postTick} merged
     * into {@code ServerLevel}, through VS's invoker {@code callGetChunks}), read from the stack: for the trace only (a
     * stack walk every tick cost more than VS's whole walk did).
     */
    static boolean askedByVs() {
        return WALKER.walk(s -> s.skip(2).limit(5).anyMatch(f -> f.getMethodName().endsWith("$postTick")
                && "net.minecraft.server.level.ServerLevel".equals(f.getClassName())));
    }

    /** The visible holders of the chunks with a ticket at their own position: what VS's walk can let through. Server thread. */
    public static List<ChunkHolder> ticketed(ChunkMap map) {
        long t0 = TRACE ? System.nanoTime() : 0;
        ChunkMapStatsAccessor a = (ChunkMapStatsAccessor) map;
        Long2ObjectLinkedOpenHashMap<ChunkHolder> visible = a.camafy$visibleChunkMap();
        Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> tickets = ((DistanceManagerStatsAccessor) a.camafy$distanceManager()).camafy$tickets();
        List<ChunkHolder> out = new ArrayList<>(Math.min(tickets.size(), visible.size()));
        LongIterator it = tickets.keySet().iterator();
        while (it.hasNext()) {
            ChunkHolder h = visible.get(it.nextLong());
            if (h != null) out.add(h);
        }
        if (TRACE) trace(map, visible, tickets, out, System.nanoTime() - t0);
        return out;
    }

    private static void trace(ChunkMap map, Long2ObjectLinkedOpenHashMap<ChunkHolder> visible,
                              Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> tickets, List<ChunkHolder> out, long nanos) {
        Stats s = STATS.computeIfAbsent(map, m -> new Stats());
        s.walks++;
        s.nanos += nanos;
        s.holders += visible.size();
        s.ticketed += out.size();
        if (s.walks % 200 == 1) {
            // VS's own way: every visible holder, kept when a ticket sits at its position
            int full = 0;
            for (ChunkHolder h : visible.values()) {
                if (tickets.containsKey(h.getPos().toLong())) full++;
            }
            s.checks++;
            if (full != out.size()) {
                s.differences++;
                LOGGER.warn("[Camafy] vs terrain scan: the whole map has {} holders with a ticket, the short list {} ({} holders)",
                        full, out.size(), visible.size());
            }
        }
        long now = System.currentTimeMillis();
        if (now - s.lastLog >= 30_000) {
            LOGGER.info("[Camafy] vs terrain scan in {}: {} walks, {} holders and {} with a ticket on average, {} us a walk; {} checks, {} differences, {} walks not VS's",
                    ((ChunkMapStatsAccessor) map).camafy$level().dimension().location(), s.walks, s.holders / Math.max(1, s.walks), s.ticketed / Math.max(1, s.walks),
                    String.format(java.util.Locale.ROOT, "%.1f", s.nanos / 1000.0 / Math.max(1, s.walks)), s.checks, s.differences, s.strangers);
            s.walks = s.nanos = s.holders = s.ticketed = 0;
            s.lastLog = now;
        }
    }
}
