package net.camacraft.camafy.client.season.dh;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.client.render.DhLodNearClip;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Distant Horizons' LODs take the blocks that change while their chunk is loaded (patch {@code dh_lods_follow_changes};
 * {@code -Dcamafy.dhLodsFollowChanges=false}). On a dedicated server DH's client makes a chunk's LOD when the chunk
 * arrives and again only after the player clicks a block in it; in single player when the server saves the chunk. What
 * changes by itself after that, water pouring from a bucket into a waterfall, a farm growing, a fire burning out, never
 * reached the LOD, and DH fades the vanilla terrain into its LODs from a little past half the render distance (89 blocks
 * at 8 chunks on a 21:9 window): a waterfall built and then walked away from faded out from there, and was gone beyond
 * the render distance, until its chunk was loaded again (the owner, 2026-11-27; harness {@code waterfall_far}: score 35
 * at 16 blocks, 19 at 112, 0 from 128 out, the LOD's tower dry, the floor's pool missing).
 *
 * <p><b>When a chunk is handed over (since the performance pass of 2026-11-28).</b> The first rule handed a changed chunk
 * over 3 s after its last change wherever it was; in a natural world blocks change all the time (random ticks, leaves,
 * fluids), and DH's threads ran hot standing still ({@code perf_explore} at night: DH-Render Loader 69 to 157% of a core
 * against 5 to 9%, 130 to 280 MB/s more allocated, about 5% fewer frames). Now:
 * <ul>
 *   <li><b>Marking</b> is one set insert per changed chunk, and only for a change DH can draw: a block replaced by another
 *       block, or its fluid changing (a change of a block's own properties, leaves' distance, a crop's age, power, is
 *       skipped: DH draws the same LOD for it); not when both blocks are air or blocks without collision and without
 *       fluid while DH leaves those out ({@code blocksToIgnore NON_COLLIDING}, the pack's: it then draws them only as a
 *       tint of the block under them); not under DH's cave culling height with no sky light where DH culls caves.</li>
 *   <li><b>Handing over</b>: a marked chunk waits while the camera is nearer to it than where DH's LODs begin to be seen
 *       (with Camafy's {@code dh_lod_near_clip} on, DH's vanilla fade start, {@link DhLodNearClip#fadeStart}; else DH's near
 *       clip plus 16; both from DH's own near clip of the moment, which shrinks while the camera moves fast; one chunk
 *       less as a margin). Once a second the marked chunks are measured (horizontally, the nearest point of each), and a
 *       marked chunk beyond that distance is handed over, the same chunk again at most every {@value #REPEAT_MS} ms;
 *       a marked chunk the client lets go is handed over as it goes. At most {@value #PER_SECOND} a second.</li>
 * </ul>
 * A chunk the player builds in and stays near is handed over only when they walk away, which is when its LOD is about to
 * be drawn. No DH type is named here: {@link DhLodChunkUpdatesImpl} has them and is only loaded with DH present.
 *
 * @since 0.1.134
 */
public final class DhLodChunkUpdates {
    static final int PER_SECOND = 8;
    /** The same chunk, still changing beyond the LOD start, is handed over again at most this often. */
    static final long REPEAT_MS = 30_000L;
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.dhLodsFollowChanges"));

    /** Chunks (ChunkPos.asLong) changed since they were last handed over. Client thread. */
    private static final LongOpenHashSet MARKED = new LongOpenHashSet();
    /** Chunk -> when it was last handed over, for {@link #REPEAT_MS}. */
    private static final Long2LongOpenHashMap HANDED_AT = new Long2LongOpenHashMap();
    private static ClientLevel markedIn;
    private static long lastKey = Long.MIN_VALUE;
    private static boolean ready;
    private static int clientTicks;
    private static long secondStart;
    private static int sentThisSecond;
    private static long sent, failed, onUnload, skippedSame, skippedHidden;
    private static volatile String lastResult = "none";
    private static volatile float lastStart = Float.NaN;
    /** DH's settings, read once a second: whether it leaves out blocks without collision, its cave culling. */
    private static volatile boolean dhIgnoresNonColliding = true;
    private static volatile int caveCullingBelow = Integer.MIN_VALUE;

    private DhLodChunkUpdates() {
    }

    /** Client setup: nothing without Distant Horizons or with the patch off. */
    public static void init(IEventBus forgeBus) {
        if (FORCED_OFF || !ModPresence.isLoaded("distanthorizons") || !Patches.isOn("dh_lods_follow_changes")) return;
        try {
            DhLodChunkUpdatesImpl.touch();
        } catch (Throwable t) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons' LODs won't take changed blocks (its API isn't usable): {}", t.toString());
            return;
        }
        ready = true;
        forgeBus.addListener(DhLodChunkUpdates::onClientTick);
        forgeBus.addListener(DhLodChunkUpdates::onChunkUnload);
        forgeBus.addListener(DhLodChunkUpdates::onLevelUnload);
        Camafy.LOGGER.info("[camafy] Distant Horizons' LODs take the blocks that change in loaded chunks, as their LODs come into view");
    }

    /** A block changed on the client (mixin {@code client.ClientLevelDhLodMixin}). Client thread; the hot path. */
    public static void blockChanged(ClientLevel level, BlockPos pos, BlockState before, BlockState after) {
        if (!ready || level == null || before == after) return;
        // the same block with other properties (leaves' distance, a crop's age, power, lit): the same LOD
        if (before.getBlock() == after.getBlock() && before.getFluidState().getType() == after.getFluidState().getType()) {
            skippedSame++;
            return;
        }
        if (dhIgnoresNonColliding && leftOutByDh(before) && leftOutByDh(after)) {
            skippedHidden++;
            return;
        }
        if (pos.getY() < caveCullingBelow && !level.dimensionType().hasCeiling() && !Level.END.equals(level.dimension())
                && level.getBrightness(LightLayer.SKY, pos) == 0) {
            skippedHidden++;
            return;
        }
        if (level != markedIn) {
            MARKED.clear();
            HANDED_AT.clear();
            markedIn = level;
            lastKey = Long.MIN_VALUE;
        }
        long key = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        if (key == lastKey) return;
        lastKey = key;
        MARKED.add(key);
    }

    /** Air, or a block without collision and without fluid: DH ({@code blocksToIgnore NON_COLLIDING}) draws none of it. */
    private static boolean leftOutByDh(BlockState state) {
        return state.isAir() || (state.getFluidState().isEmpty() && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty());
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level != markedIn) {
            if (!MARKED.isEmpty() || !UNLOADED.isEmpty() || !HANDED_AT.isEmpty()) {
                MARKED.clear();
                HANDED_AT.clear();
                UNLOADED.clear();
            }
            return;
        }
        long now = System.currentTimeMillis();
        while (!UNLOADED.isEmpty()) {
            if (!allowance(now)) return;
            hand(level, UNLOADED.pollFirst(), true, now);
        }
        if (++clientTicks % 20 != 0 || MARKED.isEmpty()) return;
        // once a second: DH's settings and where its LODs begin to be seen, then the marked chunks beyond that
        readDhSettings();
        float start = lodStart();
        lastStart = start;
        lastKey = Long.MIN_VALUE;
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double limit = (double) start * start;
        LongIterator it = MARKED.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            int minX = ChunkPos.getX(key) << 4, minZ = ChunkPos.getZ(key) << 4;
            double dx = cam.x < minX ? minX - cam.x : cam.x > minX + 16 ? cam.x - (minX + 16) : 0.0;
            double dz = cam.z < minZ ? minZ - cam.z : cam.z > minZ + 16 ? cam.z - (minZ + 16) : 0.0;
            if (dx * dx + dz * dz <= limit) continue;
            if (now - HANDED_AT.getOrDefault(key, Long.MIN_VALUE / 2) < REPEAT_MS) continue;
            if (!allowance(now)) return;
            it.remove();
            LevelChunk chunk = level.getChunkSource().getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            if (chunk != null) hand(level, chunk, false, now);
        }
    }

    /** Blocks from the camera beyond which a changed chunk is handed over: where DH's LODs begin to be seen, less a chunk. */
    private static float lodStart() {
        float near = Float.NaN;
        try {
            near = DhLodChunkUpdatesImpl.nearClipBlocks();
        } catch (Throwable ignored) {
        }
        float start;
        if (Float.isNaN(near)) {
            // DH's near clip unreadable: half the render distance, nearer than DH's LODs begin at any setting
            var options = Minecraft.getInstance().options;
            start = options.getEffectiveRenderDistance() * 8.0F;
        } else if (CamafyClientConfig.distantHorizonsLodsStartAtVanillaFade() && !"false".equals(System.getProperty("camafy.dhLodsStartAtVanillaFade"))) {
            start = DhLodNearClip.fadeStart(near);
        } else {
            start = near + 16.0F;
        }
        return Math.max(16.0F, start - 16.0F);
    }

    private static void readDhSettings() {
        try {
            dhIgnoresNonColliding = DhLodChunkUpdatesImpl.ignoresNonColliding();
            caveCullingBelow = DhLodChunkUpdatesImpl.caveCullingBelow();
        } catch (Throwable t) {
            dhIgnoresNonColliding = false;
            caveCullingBelow = Integer.MIN_VALUE;
        }
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel level) || level != markedIn) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;
        long key = chunk.getPos().toLong();
        HANDED_AT.remove(key);
        if (!MARKED.remove(key)) return;
        lastKey = Long.MIN_VALUE;
        // through the same limit as the rest: now if this second has room, else kept for the next ticks (the chunk's
        // data is read when it is handed over; flying fast, the oldest waiting ones are dropped past UNLOADED_MAX)
        long now = System.currentTimeMillis();
        if (allowance(now)) hand(level, chunk, true, now);
        else {
            if (UNLOADED.size() >= UNLOADED_MAX) {
                UNLOADED.pollFirst();
                droppedOnUnload++;
            }
            UNLOADED.addLast(chunk);
        }
    }

    /** Chunks unloaded while the second's allowance was spent, handed over first in the next ticks. Client thread. */
    private static final java.util.ArrayDeque<LevelChunk> UNLOADED = new java.util.ArrayDeque<>();
    private static final int UNLOADED_MAX = 64;
    private static long droppedOnUnload;

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == markedIn) {
            MARKED.clear();
            HANDED_AT.clear();
            UNLOADED.clear();
            markedIn = null;
            lastKey = Long.MIN_VALUE;
        }
    }

    /** Whether another chunk may go this second (the rest wait for the next ticks). */
    private static boolean allowance(long now) {
        if (now - secondStart >= 1000L) {
            secondStart = now;
            sentThisSecond = 0;
        }
        return sentThisSecond < PER_SECOND;
    }

    private static void hand(ClientLevel level, LevelChunk chunk, boolean unloading, long now) {
        sentThisSecond++;
        if (!unloading) HANDED_AT.put(chunk.getPos().toLong(), now);
        String result;
        try {
            result = DhLodChunkUpdatesImpl.submit(level, chunk);
        } catch (Throwable t) {
            result = t.toString();
        }
        if (result == null) {
            sent++;
            if (unloading) onUnload++;
        } else {
            failed++;
            lastResult = result;
        }
    }

    /** For the harness and {@code /camafy}: what was handed to DH and what was left. */
    public static String describe() {
        return ready ? "sent " + sent + " (" + onUnload + " as they unloaded, " + UNLOADED.size() + " unloaded waiting, " + droppedOnUnload
                + " unloaded dropped), failed " + failed + ", marked " + MARKED.size() + ", skipped " + skippedSame + " same-block and "
                + skippedHidden + " unseen changes, LOD start " + lastStart + ", last failure " + lastResult
                : "off";
    }
}
