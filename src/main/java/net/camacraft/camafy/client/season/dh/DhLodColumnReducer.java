package net.camacraft.camafy.client.season.dh;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * How a LOD column with more vertical slices than Distant Horizons draws is cut down, without ever joining what floats
 * to the ground ({@link DhLodColumns}). Distant Horizons 3.4 draws at most a few slices a column (six at its Medium
 * vertical quality, four at Low and for coarser LODs); its {@code RenderDataPointReducingList.reduce} first merges
 * slices that touch, then takes the smallest thing left, whatever it is: a floating slice between two gaps is dropped,
 * a gap between two slices is filled by stretching the upper slice down over it and over the slice below; then it
 * drops models, and at last stretches whatever is lowest but one down to the bottom. When the gap is the open air
 * between a tree's crown and the ground, a branch or leaf of the crown becomes a column down to the grass, one block
 * wide; the plants on the ground and the leaves (drawn as models, which nothing may absorb), cave growth and lakes
 * below are what use the slices up.
 *
 * <p>This order instead, with one rule throughout, that a gap of more than {@code gap} blocks is never filled:
 * <ol>
 *   <li>Distant Horizons' merge of very small slices that touch, and of all slices that touch (its own code);</li>
 *   <li>the small things, smallest first: a gap of at most {@code gap} blocks is filled, a floating slice of at most
 *       {@code gap} blocks goes, three slices that touch become one (its rule, with the limit);</li>
 *   <li>the models, lowest first (its own code, moved up: a plant on the ground goes before a bough does), and the
 *       small things again, since a model that is gone is a gap;</li>
 *   <li>floating slices of any size, smallest first: a slice with open air above and below goes, the gap stays;</li>
 *   <li>when nothing floats any more, the lowest two slices that touch and could not be merged before (water on
 *       stone, glass) become one, and the floating slices are looked at again;</li>
 *   <li>should anything still be over (what cannot be dropped by then is the highest slice and the lowest), the
 *       smallest slice that is not the lowest goes, never a gap. Distant Horizons' own last step, which stretches a
 *       slice down to the bottom, is not used.</li>
 * </ol>
 * So what floats stays floating: a crown, an island, a bridge. Only this class names the reducer, through method
 * handles found once; it has no other dependency, so the workspace's offline check
 * ({@code TESTING\tools\dh_lods}) runs this very file against Distant Horizons' jar.
 *
 * @since 0.1.161
 */
public final class DhLodColumnReducer {
    private static final int NONE = 65535;

    private DhLodColumnReducer() {
    }

    /**
     * Cuts {@code list} (a populated {@code RenderDataPointReducingList}) down to {@code target} visible slices.
     * Returns how far it had to go: 0 Distant Horizons' own merges were enough, 1 the small things, 2 the models,
     * 3 floating slices, 4 touching slices, 5 the last step.
     */
    public static int reduce(Object list, int target, int gap) throws Throwable {
        if ((boolean) H.MERGE_VERY_SMALL.invokeExact(list, target)) return 0;
        if ((boolean) H.MERGE_CONNECTED.invokeExact(list, target)) return 0;
        if (leastImportant(list, target, gap, gap)) return 1;
        boolean enough = (boolean) H.DROP_MODELS.invokeExact(list, target);
        if (enough || leastImportant(list, target, gap, gap)) return 2;
        int step = 3;
        while (!leastImportant(list, target, Integer.MAX_VALUE, gap)) {
            if (!mergeLowestTouching(list)) {
                dropSmallest(list, target);
                return 5;
            }
            step = 4;
            if ((int) H.VISIBLE_COUNT.invokeExact(list) <= target) break;
        }
        return step;
    }

    /**
     * Distant Horizons' {@code removeLeastImportantSegments} with two limits: a visible slice between two gaps is
     * dropped only up to {@code maxDrop} blocks, a gap between two visible slices is filled only up to
     * {@code maxFill} blocks. Smallest first, from the start again after each change, as there.
     */
    private static boolean leastImportant(Object list, int target, int maxDrop, int maxFill) throws Throwable {
        int center = (int) H.SMALLEST.invokeExact(list);
        while (center != NONE) {
            if ((int) H.VISIBLE_COUNT.invokeExact(list) <= target) return true;
            int lower = (int) H.LOWER.invokeExact(list, center), higher = (int) H.HIGHER.invokeExact(list, center);
            boolean changed = false;
            // a model that was dropped is a gap like any other: only a model still drawn may not be stretched down
            if (lower != NONE && higher != NONE && (int) H.ALPHA.invokeExact(list, lower) == (int) H.ALPHA.invokeExact(list, higher)
                    && !((boolean) H.IS_MODEL.invokeExact(list, higher) && (boolean) H.IS_VISIBLE.invokeExact(list, higher))) {
                int size = (int) H.SIZE.invokeExact(list, center);
                boolean centerVisible = (boolean) H.IS_VISIBLE.invokeExact(list, center);
                boolean neighboursVisible = (boolean) H.IS_VISIBLE.invokeExact(list, lower);
                // a slice between two slices it touches (all three become one: no air is filled), a slice between two gaps,
                // a gap between two slices, or three gaps in a row (a model that was dropped)
                boolean allowed = centerVisible ? neighboursVisible || size <= maxDrop : !neighboursVisible || size <= maxFill;
                if (allowed) {
                    H.SET_MIN_Y.invokeExact(list, higher, (int) H.MIN_Y.invokeExact(list, lower));
                    H.RESORT.invokeExact(list, higher);
                    H.REMOVE.invokeExact(list, lower);
                    H.REMOVE.invokeExact(list, center);
                    changed = true;
                }
            }
            center = changed ? (int) H.SMALLEST.invokeExact(list) : (int) H.BIGGER.invokeExact(list, center);
        }
        return (int) H.VISIBLE_COUNT.invokeExact(list) <= target;
    }

    /** The lowest two visible slices that touch become one, the upper one stretched down over the lower; false when no two touch. */
    private static boolean mergeLowestTouching(Object list) throws Throwable {
        for (int node = (int) H.LOWEST.invokeExact(list); node != NONE; node = (int) H.HIGHER.invokeExact(list, node)) {
            int up = (int) H.HIGHER.invokeExact(list, node);
            if (up == NONE) return false;
            if ((boolean) H.IS_VISIBLE.invokeExact(list, node) && (boolean) H.IS_VISIBLE.invokeExact(list, up)) {
                H.SET_MIN_Y.invokeExact(list, up, (int) H.MIN_Y.invokeExact(list, node));
                H.RESORT.invokeExact(list, up);
                H.REMOVE.invokeExact(list, node);
                return true;
            }
        }
        return false;
    }

    /** The last step: the smallest visible slice that is not the lowest one is hidden, until few enough are left. */
    private static void dropSmallest(Object list, int target) throws Throwable {
        while ((int) H.VISIBLE_COUNT.invokeExact(list) > target) {
            int lowestVisible = NONE;
            for (int node = (int) H.LOWEST.invokeExact(list); node != NONE; node = (int) H.HIGHER.invokeExact(list, node)) {
                if ((boolean) H.IS_VISIBLE.invokeExact(list, node)) {
                    lowestVisible = node;
                    break;
                }
            }
            int victim = NONE;
            for (int node = (int) H.SMALLEST.invokeExact(list); node != NONE; node = (int) H.BIGGER.invokeExact(list, node)) {
                if (node != lowestVisible && (boolean) H.IS_VISIBLE.invokeExact(list, node)) {
                    victim = node;
                    break;
                }
            }
            if (victim == NONE) return;
            H.SET_ALPHA.invokeExact(list, victim, 0);
            H.SET_VISIBLE_COUNT.invokeExact(list, (int) H.VISIBLE_COUNT.invokeExact(list) - 1);
        }
    }

    /** The list's slices from the lowest up, for a log line: "minY..maxY" with "m" for a model and "-" for a gap. */
    public static String describe(Object list) {
        StringBuilder out = new StringBuilder();
        try {
            for (int node = (int) H.LOWEST.invokeExact(list); node != NONE; node = (int) H.HIGHER.invokeExact(list, node)) {
                int minY = (int) H.MIN_Y.invokeExact(list, node);
                boolean visible = (boolean) H.IS_VISIBLE.invokeExact(list, node);
                out.append(out.length() == 0 ? "" : " ").append(minY).append("..").append(minY + (int) H.SIZE.invokeExact(list, node));
                if (!visible) out.append('-');
                else out.append('a').append((int) H.ALPHA.invokeExact(list, node) >> 4);
                if ((boolean) H.IS_MODEL.invokeExact(list, node)) out.append('m');
            }
        } catch (Throwable t) {
            out.append(" ?").append(t);
        }
        return out.toString();
    }

    /** Whether the reducer's members were found (false: a Distant Horizons this was not written for). */
    public static boolean ready() {
        try {
            return H.SMALLEST != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Distant Horizons' reducer, by name: its class is not on Camafy's compile path. */
    private static final class H {
        static final MethodHandle MERGE_VERY_SMALL, MERGE_CONNECTED, DROP_MODELS, SMALLEST, LOWEST, LOWER, HIGHER, BIGGER, SIZE,
                ALPHA, IS_VISIBLE, IS_MODEL, MIN_Y, SET_MIN_Y, RESORT, REMOVE, VISIBLE_COUNT, SET_ALPHA, SET_VISIBLE_COUNT;

        static {
            try {
                Class<?> c = Class.forName("com.seibel.distanthorizons.core.util.RenderDataPointReducingList", false, DhLodColumnReducer.class.getClassLoader());
                MethodHandles.Lookup in = MethodHandles.privateLookupIn(c, MethodHandles.lookup());
                MethodType intToBool = MethodType.methodType(boolean.class, int.class), intToInt = MethodType.methodType(int.class, int.class);
                MethodType noneToInt = MethodType.methodType(int.class), intToVoid = MethodType.methodType(void.class, int.class);
                MERGE_VERY_SMALL = generic(in.findVirtual(c, "mergeVerySmallConnectedSegments", intToBool));
                MERGE_CONNECTED = generic(in.findVirtual(c, "mergeConnectedSegments", intToBool));
                DROP_MODELS = generic(in.findVirtual(c, "dropModelSegments", intToBool));
                SMALLEST = generic(in.findVirtual(c, "getSmallest", noneToInt));
                LOWEST = generic(in.findVirtual(c, "getLowest", noneToInt));
                VISIBLE_COUNT = generic(in.findVirtual(c, "getSizeWithoutAir", noneToInt));
                LOWER = generic(in.findVirtual(c, "getLower", intToInt));
                HIGHER = generic(in.findVirtual(c, "getHigher", intToInt));
                BIGGER = generic(in.findVirtual(c, "getBigger", intToInt));
                SIZE = generic(in.findVirtual(c, "getSize", intToInt));
                ALPHA = generic(in.findVirtual(c, "getAlpha", intToInt));
                MIN_Y = generic(in.findVirtual(c, "getMinY", intToInt));
                IS_VISIBLE = generic(in.findVirtual(c, "isIndexVisible", intToBool));
                IS_MODEL = generic(in.findVirtual(c, "isModel", intToBool));
                SET_MIN_Y = generic(in.findVirtual(c, "setMinY", MethodType.methodType(void.class, int.class, int.class)));
                RESORT = generic(in.findVirtual(c, "resortSize", intToVoid));
                REMOVE = generic(in.findVirtual(c, "remove", intToVoid));
                SET_ALPHA = generic(in.findVirtual(c, "setAlpha", MethodType.methodType(void.class, int.class, int.class)));
                SET_VISIBLE_COUNT = generic(in.findVirtual(c, "setSizeWithoutAir", intToVoid));
            } catch (ReflectiveOperationException e) {
                throw new ExceptionInInitializerError(e);
            }
        }

        /** The handle with its receiver typed as Object, so it can be called exactly from code that cannot name the class. */
        private static MethodHandle generic(MethodHandle handle) {
            return handle.asType(handle.type().changeParameterType(0, Object.class));
        }
    }
}
