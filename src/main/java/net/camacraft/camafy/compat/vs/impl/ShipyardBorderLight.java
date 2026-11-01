package net.camacraft.camafy.compat.vs.impl;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Valkyrien Skies ship faces drawn black next to a chunk border in the shipyard ({@code valkyrienSkies.shipyardBorderLight}).
 *
 * <p>The owner (2026-10-10, the main pack): one-block ships and chairs with whole faces pitch black by day. In the main
 * pack (vanilla's light engine; the small test pack runs Starlight and never shows it) the air cells next to a ship's
 * blocks that lie in the NEXT chunk of the shipyard were found at sky and block light 0 on the server, and the client
 * had the same (pack harness {@code instrender}, its {@code light} record: 2 to 9 of every 48 cells round eight one-block
 * ships; Valkyrien Skies centres a ship on a chunk corner, so even a one-block ship has two faces across a border). A
 * face takes the light of the cell in front of it: Valkyrien Skies' draw and the instanced draw both showed those faces
 * black. The same with {@code shipyardChunksWithoutHalo} off. Those chunks' light was never brought up to date with
 * the ship next to them.</p>
 *
 * <p>Once a loaded ship's own chunks are all in, and again ten seconds later, each air cell next to one of its blocks
 * across a chunk border is handed to the light engine to be worked out again ({@code LevelLightEngine.checkBlock}): an
 * open column takes the sky's light, anything else pulls it in from its neighbours, as after any block change. A few
 * cells a ship (the columns on its chunk borders), once per load; the client gets the result as any light update.</p>
 *
 * <p>Off ({@code -Dcamafy.shipyardBorderLight=false} forces it off for a run): nothing is relit. Remove this class, its
 * three listener lines in {@code CamafyVs} and the switch once Valkyrien Skies lights shipyard chunk borders itself.</p>
 *
 * @since 0.1.36
 */
public final class ShipyardBorderLight {
    /** Ticks between looks at a level's ships. */
    private static final int EVERY_TICKS = 20;
    /** The second pass, this long after the first (a neighbouring chunk that came in late). */
    private static final long SECOND_PASS_TICKS = 200;
    /** Cells handed to the light engine per level and look, at most (a fleet loading at once is spread out). */
    private static final int BUDGET = 20_000;
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipyardBorderLight"));

    /** Per level: ship id -> game time of its first pass (negated once the second is done). */
    private static final Map<ServerLevel, Long2LongOpenHashMap> PASSES = new WeakHashMap<>();
    private static volatile long cellsChecked;

    private ShipyardBorderLight() {
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (FORCED_OFF || !CamafyConfig.shipyardBorderLight() || !Ships.available()) return;
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return; // frozen (/tick): the game time stands, no every-tick pass
        long now = level.getGameTime();
        if (now % EVERY_TICKS != 0) return;
        LongSet loaded = Ships.loadedIds(level);
        Long2LongOpenHashMap passes = PASSES.computeIfAbsent(level, l -> new Long2LongOpenHashMap());
        // a ship that unloaded is looked at again when it comes back
        passes.long2LongEntrySet().removeIf((Long2LongMap.Entry e) -> !loaded.contains(e.getLongKey()));
        int budget = BUDGET;
        for (long id : loaded) {
            if (budget <= 0) break;
            long first = passes.get(id);
            if (first < 0) continue; // both passes done
            if (first > 0 && now - first < SECOND_PASS_TICKS) continue;
            BoundingBox box = ShipRef.of(level, id).shipyardBlocks();
            if (box == null || !chunksIn(level, box)) continue;
            budget -= relight(level, box);
            passes.put(id, first == 0 ? Math.max(1, now) : -1);
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) PASSES.remove(level);
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        PASSES.clear();
    }

    /** Cells handed to the light engine since start (for the pack harness). */
    public static long cellsChecked() {
        return cellsChecked;
    }

    /** Whether every chunk the ship's blocks are in is loaded in full (never loads one). */
    private static boolean chunksIn(ServerLevel level, BoundingBox box) {
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }

    /** Hands the light engine every air cell next to one of the ship's blocks across a chunk border; how many. */
    private static int relight(ServerLevel level, BoundingBox box) {
        LevelLightEngine light = level.getChunkSource().getLightEngine();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int n = 0;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            boolean edgeX = (x & 15) == 0 || (x & 15) == 15;
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (!edgeX && (z & 15) != 0 && (z & 15) != 15) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    if (chunk.getBlockState(pos.set(x, y, z)).isAir()) continue;
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        int nx = x + d.getStepX(), nz = z + d.getStepZ();
                        if (nx >> 4 == x >> 4 && nz >> 4 == z >> 4) continue; // the same chunk: lit with the block
                        LevelChunk next = level.getChunkSource().getChunkNow(nx >> 4, nz >> 4);
                        BlockPos cell = new BlockPos(nx, y, nz);
                        if (next != null) {
                            BlockState state = next.getBlockState(cell);
                            if (!state.isAir() && state.isSolidRender(level, cell)) continue;
                        }
                        light.checkBlock(cell);
                        n++;
                    }
                }
            }
        }
        cellsChecked += n;
        return n;
    }
}
