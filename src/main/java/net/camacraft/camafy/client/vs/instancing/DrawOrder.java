package net.camacraft.camafy.client.vs.instancing;

import java.util.Arrays;

/**
 * Places in a draw order that is kept from frame to frame: numbers that rise from the thing drawn first to the one drawn
 * last. A thing whose place changes costs a new draw ({@code FlywheelShips}: an instancer of its own), so things keep
 * their places while their order allows it, and one that comes in between gets a place between theirs.
 */
public final class DrawOrder {
    /** The room left above the last place, for things that come in between later. */
    private static final int GAP = 1024;
    /** Past this the places start again from the bottom. */
    private static final int TOP = 1 << 30;

    private DrawOrder() {
    }

    /**
     * Makes the first {@code n} places rise, all of them above {@code floor}: {@code places[i]} is the place the i-th thing in
     * the wanted order has now (one not above {@code floor}: none yet) and is changed only where it doesn't fit.
     */
    public static void arrange(int[] places, int n, int floor) {
        int last = floor;
        for (int i = 0; i < n; i++) {
            if (places[i] <= last) {
                int next = 0;
                for (int j = i + 1; j < n && next == 0; j++) {
                    if (places[j] > last) next = places[j];
                }
                places[i] = next == 0 ? last + GAP : last + Math.max(1, (next - last) / 2);
            }
            last = places[i];
        }
        if (last > TOP) {
            for (int i = 0; i < n; i++) places[i] = floor + (i + 1) * GAP;
        }
    }

    /**
     * The order in which a model's see-through faces are drawn: the ones nearest to the middle of them all first. They write
     * depth, so a face drawn before one behind it hides that; and seen from outside, what lies behind the near wall of a glass
     * box, a tank or a cabin is nearer to its middle.
     *
     * @param centres each face's centre: x, y, z, x, y, z, ...
     * @return the faces' numbers in drawing order
     */
    public static int[] fromTheMiddle(float[] centres) {
        int n = centres.length / 3;
        double x = 0, y = 0, z = 0;
        for (int i = 0; i < n; i++) {
            x += centres[i * 3];
            y += centres[i * 3 + 1];
            z += centres[i * 3 + 2];
        }
        x /= Math.max(1, n);
        y /= Math.max(1, n);
        z /= Math.max(1, n);
        // the distance in the upper half (a float's bits rise with a positive number), the face's number in the lower
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            double dx = centres[i * 3] - x, dy = centres[i * 3 + 1] - y, dz = centres[i * 3 + 2] - z;
            keys[i] = (long) Float.floatToIntBits((float) (dx * dx + dy * dy + dz * dz)) << 32 | i;
        }
        Arrays.sort(keys);
        int[] order = new int[n];
        for (int i = 0; i < n; i++) order[i] = (int) keys[i];
        return order;
    }
}
