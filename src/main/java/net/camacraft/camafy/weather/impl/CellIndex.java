package net.camacraft.camafy.weather.impl;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.weather.WeatherCell;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * A grid of {@link #BUCKET}-block squares, each listing the cells whose area overlaps it, so a
 * per-position query looks at one bucket (usually zero to two cells) whatever the number of cells.
 * A cell is re-indexed only when its bounding square crosses a bucket line. The bucket map is
 * rebuilt whole and published as a new object, so readers on other threads never see it
 * mid-change.
 */
public final class CellIndex {
    public static final int SHIFT = 7;
    public static final int BUCKET = 1 << SHIFT;

    private static final Comparator<WeatherCell> ORDER =
            Comparator.<WeatherCell>comparingInt(c -> c.profile().priority()).thenComparingLong(WeatherCell::id);

    private volatile Long2ObjectOpenHashMap<WeatherCell[]> buckets = new Long2ObjectOpenHashMap<>();

    public WeatherCell[] candidates(double x, double z) {
        WeatherCell[] found = buckets.get(key(Mth.floor(x) >> SHIFT, Mth.floor(z) >> SHIFT));
        return found == null ? WeatherSource.NONE : found;
    }

    /** Re-indexes everything. Owner thread only. */
    public void rebuild(Collection<? extends CellBase> cells) {
        Long2ObjectOpenHashMap<List<WeatherCell>> lists = new Long2ObjectOpenHashMap<>();
        for (CellBase cell : cells) {
            cell.updateSpan();
            for (int bx = cell.spanMinX; bx <= cell.spanMaxX; bx++) {
                for (int bz = cell.spanMinZ; bz <= cell.spanMaxZ; bz++) {
                    lists.computeIfAbsent(key(bx, bz), k -> new ArrayList<>(2)).add(cell);
                }
            }
        }
        Long2ObjectOpenHashMap<WeatherCell[]> next = new Long2ObjectOpenHashMap<>(lists.size());
        for (Long2ObjectMap.Entry<List<WeatherCell>> e : lists.long2ObjectEntrySet()) {
            List<WeatherCell> list = e.getValue();
            if (list.size() > 1) list.sort(ORDER);
            next.put(e.getLongKey(), list.toArray(WeatherSource.NONE));
        }
        buckets = next;
    }

    public void clear() {
        buckets = new Long2ObjectOpenHashMap<>();
    }

    public static long key(int bx, int bz) {
        return ((long) bx << 32) | (bz & 0xFFFFFFFFL);
    }
}
