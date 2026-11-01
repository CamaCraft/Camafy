package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.camacraft.camafy.liquid.coating.Coatings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Ships' coats ({@link Coatings#ofShip}, {@code liquids.coatings}): once a second each loaded ship's world box is
 * sampled at 27 points (three a side), and the liquid most of them are in coats the ship by the share of them,
 * with the rules an entity's coat has ({@link Coatings#shipLook}); rain on its top counts as water on a third of
 * it, and so (since 0.1.36) does a liquid the ship carries open to the air: a bucket of gasoline poured onto its deck
 * coats it as dipping it would, a tank sealed inside it doesn't. A ship afloat is wet (its lower points are in the water), one dipped in a fuel carries the fuel: what a coat
 * does to a ship is {@link ShipFire}'s (a fuel's coat catches at once, from a flame within its reach, and burns
 * longer; a wet one is slow to catch). A few block reads a ship a second, never loading a chunk. After each look
 * the level's ship coats go to its players ({@link Coatings#syncShips}, since 0.1.35), whose clients draw drips off
 * the coated ships.
 *
 * @since 0.1.33
 */
public final class ShipCoats {
    /** Ticks between two looks at a level's ships. */
    static final int EVERY = 20;
    /** Liquid blocks a ship carries looked at a look, at most, and how far (blocks) one is followed out to open air. */
    static final int CARRIED_BLOCKS = 64, OPEN_REACH = 16;

    private ShipCoats() {}

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return; // frozen (/tick): coats keep
        if ((level.getGameTime() + 7) % EVERY != 0) return;
        LongOpenHashSet seen = new LongOpenHashSet();
        Ships.forEachLoaded(level, ref -> {
            seen.add(ref.id());
            try {
                look(level, ref);
            } catch (RuntimeException ignored) {
                // a ship half unloaded this tick: looked at again next time
            }
        });
        // a ship that isn't loaded keeps its coat (saved); one that is gone for good loses it
        if (level.getGameTime() % 1200 < EVERY) Coatings.keepShips(level, id -> seen.contains(id) || ShipRef.ofAny(level, id).exists());
        // the level's players learn the coats for the drips their clients draw (0.1.35)
        Coatings.syncShips(level);
    }

    private static void look(ServerLevel level, ShipRef ref) {
        AABB box = ref.worldAabb();
        if (box == null) return;
        Map<LiquidProperties, int[]> counts = null;
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 27; i++) {
            double x = box.minX + box.getXsize() * (0.1 + 0.4 * (i % 3));
            double y = box.minY + box.getYsize() * (0.1 + 0.4 * (i / 3 % 3));
            double z = box.minZ + box.getZsize() * (0.1 + 0.4 * (i / 9));
            cell.set(Math.floor(x), Math.floor(y), Math.floor(z));
            if (level.isOutsideBuildHeight(cell)) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(cell.getX() >> 4, cell.getZ() >> 4);
            if (chunk == null) continue;
            FluidState fluid = chunk.getFluidState(cell);
            if (fluid.isEmpty()) continue;
            LiquidProperties liquid = Liquids.of(fluid).orElse(null);
            if (liquid == null || !liquid.coat().coats()) continue;
            if (counts == null) counts = new IdentityHashMap<>();
            counts.computeIfAbsent(liquid, k -> new int[1])[0]++;
        }
        LiquidProperties in = null;
        int most = 0;
        if (counts != null) {
            for (Map.Entry<LiquidProperties, int[]> e : counts.entrySet()) {
                if (e.getValue()[0] > most) {
                    most = e.getValue()[0];
                    in = e.getKey();
                }
            }
        }
        double share = most / 27.0;
        if (in == null) {
            // a liquid on the ship itself, open to the air (poured onto its deck): a third of it, as rain (0.1.36)
            LiquidProperties carried = carried(level, ref);
            if (carried != null) {
                in = carried;
                share = 1.0 / 3.0;
            }
        }
        if (in == null && level.isRaining()
                && level.isRainingAt(BlockPos.containing(box.getCenter().x, box.maxY + 0.5, box.getCenter().z))) {
            in = Liquids.WATER;
            share = 1.0 / 3.0;
        }
        Coatings.shipLook(level, ref.id(), in, share, EVERY);
    }

    /**
     * The coating liquid most of the liquid blocks the ship carries (in its shipyard) are, of those open to the air: a
     * straight line from the block out of the ship's box through air or liquid only, along one of the six directions
     * (a puddle on the deck, a liquid that ran off its edge). A liquid sealed in a tank isn't. Null for none. A ship
     * carrying no liquid costs a palette look per section.
     */
    private static LiquidProperties carried(ServerLevel level, ShipRef ref) {
        BoundingBox bounds = ref.shipyardBlocks();
        if (bounds == null) return null;
        Map<LiquidProperties, int[]> counts = new IdentityHashMap<>();
        int[] seen = {0};
        ref.forEachBlock(ShipCoats::coatingLiquid, (pos, state) -> {
            if (seen[0]++ >= CARRIED_BLOCKS || !open(level, pos, bounds)) return;
            LiquidProperties liquid = Liquids.of(state.getFluidState()).orElse(null);
            if (liquid != null) counts.computeIfAbsent(liquid, k -> new int[1])[0]++;
        });
        LiquidProperties best = null;
        int most = 0;
        for (Map.Entry<LiquidProperties, int[]> e : counts.entrySet()) {
            if (e.getValue()[0] > most) {
                most = e.getValue()[0];
                best = e.getKey();
            }
        }
        return best;
    }

    private static boolean coatingLiquid(BlockState state) {
        FluidState fluid = state.getFluidState();
        return !fluid.isEmpty() && Liquids.of(fluid).map(l -> l.coat().coats()).orElse(false);
    }

    /** Whether a straight line from {@code pos} leaves the ship's box through air and liquid only, along some direction. */
    private static boolean open(ServerLevel level, BlockPos pos, BoundingBox bounds) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            cursor.set(pos);
            for (int i = 0; i < OPEN_REACH; i++) {
                cursor.move(d);
                if (!bounds.isInside(cursor)) return true;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cursor.getX() >> 4, cursor.getZ() >> 4);
                if (chunk == null || level.isOutsideBuildHeight(cursor)) break;
                BlockState state = chunk.getBlockState(cursor);
                if (!state.isAir() && state.getFluidState().isEmpty()) break; // a block of the ship closes it this way
            }
        }
        return false;
    }
}
