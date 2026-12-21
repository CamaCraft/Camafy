package net.camacraft.camafy.client.season.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;

import java.util.concurrent.atomic.LongAdder;

/**
 * What floats stays floating on Distant Horizons' LODs (patch {@code dh_lod_columns}, mixin
 * {@code client.distanthorizons.DhReducingListColumnsMixin}, {@code -Dcamafy.dhLodColumns=false}; the gap that may
 * still be filled, in blocks: {@code -Dcamafy.dhLodColumnGap}, default 3).
 *
 * <p>Under a giant tree's crown, thin columns of leaves stood from the lowest leaves down to the ground on the LODs,
 * and were gone as the real chunks came in. Distant Horizons 3.4 draws a column in at most a few vertical slices (six
 * at Medium vertical quality for the nearest LODs, four at Low and for coarser ones); where a column holds more (a
 * crown in layers, a plant on the ground, a cave with growth or a lake below), it merges, and its last steps fill the
 * gap between two slices by stretching the upper one down, whichever gap is the smallest thing left: the open air
 * under the crown, when everything else has gone. {@link DhLodColumnReducer} cuts such a column down in another order
 * (small gaps and scraps, then models, then floating slices, then slices that touch) and never fills a gap of more
 * than a few blocks, so a crown, a floating island or a bridge keeps the air under it at every vertical quality; what
 * a column gives up instead is its plants and its smallest floating scraps. Over a client's LOD data round the pack's
 * giant trees (the workspace's offline check, {@code TESTING\tools\dh_lods}: Distant Horizons' own reducer run on the
 * 30,197 columns of nine LOD sections that need cutting down to four slices): 381 columns that fill six or more blocks
 * of air in a row as shipped, 61 of them over twenty, none with the patch; less air filled in all (5,694 blocks
 * against 15,290) and no more solid blocks dropped (13,328 against 14,057).
 *
 * <p>If the reducer's members are not found (another Distant Horizons), the patch stands down for the session with
 * one line in the log.
 *
 * @since 0.1.161
 */
public final class DhLodColumns {
    private static final int GAP = Math.max(0, Integer.getInteger("camafy.dhLodColumnGap", 3));
    private static final LongAdder REDUCED = new LongAdder(), KEPT = new LongAdder();
    /** {@code -Dcamafy.dhLodColumnsLog=<n>}: the first n columns that needed more than merges, written to the log before and after. */
    private static final java.util.concurrent.atomic.AtomicInteger LOG_LEFT = new java.util.concurrent.atomic.AtomicInteger(Math.max(0, Integer.getInteger("camafy.dhLodColumnsLog", 0)));
    private static volatile boolean failed;
    private static volatile Boolean on;

    private DhLodColumns() {
    }

    /** Whether the patch runs (its switch and Camafy's patch list; read once). */
    public static boolean on() {
        Boolean o = on;
        if (o == null) {
            o = Patches.isOn("dh_lod_columns") && !"false".equals(System.getProperty("camafy.dhLodColumns"));
            on = o;
        }
        return o && !failed;
    }

    /** Columns cut down by this patch since the client started (for the harness: proves the mixin applied). */
    public static long reduced() {
        return REDUCED.sum();
    }

    /** Of those, the columns Distant Horizons' own merges of touching slices were not enough for: where a gap could have been filled. */
    public static long kept() {
        return KEPT.sum();
    }

    /** Cuts the list down to {@code target} slices; false to let Distant Horizons do it (the patch off or stood down). */
    public static boolean reduce(Object reducingList, int target) {
        if (!on()) return false;
        try {
            String before = LOG_LEFT.get() > 0 ? DhLodColumnReducer.describe(reducingList) : null;
            int step = DhLodColumnReducer.reduce(reducingList, target, GAP);
            REDUCED.increment();
            if (step > 0) KEPT.increment();
            if (before != null && step >= Integer.getInteger("camafy.dhLodColumnsLogStep", 2) && LOG_LEFT.getAndDecrement() > 0) {
                Camafy.LOGGER.info("[camafy] LOD column cut to {} slices at step {}: {} -> {}", target, step, before, DhLodColumnReducer.describe(reducingList));
            }
            return true;
        } catch (Throwable t) {
            // the list is whole after any step, so Distant Horizons' own reduce can go on from where this stopped
            if (!failed) {
                failed = true;
                Camafy.LOGGER.warn("[camafy] Distant Horizons' column reducer could not be driven ({}): its LOD columns are cut down as it ships them", t.toString());
            }
            return false;
        }
    }
}
