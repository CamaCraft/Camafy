package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.camacraft.camafy.liquid.coating.Coatings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Ships' coats ({@link Coatings#ofShip}, {@code liquids.coatings}): once a second each loaded ship's world box is
 * sampled at 27 points (three a side), and the liquid most of them are in coats the ship by the share of them,
 * with the rules an entity's coat has ({@link Coatings#shipLook}); rain on its top counts as water on a third of
 * it. A ship afloat is wet (its lower points are in the water), one dipped in a fuel carries the fuel: what a coat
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

    private ShipCoats() {}

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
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
        if (in == null && level.isRaining()
                && level.isRainingAt(BlockPos.containing(box.getCenter().x, box.maxY + 0.5, box.getCenter().z))) {
            in = Liquids.WATER;
            share = 1.0 / 3.0;
        }
        Coatings.shipLook(level, ref.id(), in, share, EVERY);
    }
}
