package net.camacraft.camafy.client.compat.jei.start;

/**
 * JEI works out its grindstone recipes on a grindstone menu of its own, one item at a time (patch
 * {@code jei_faster_start}). Each of the two slots it fills makes the menu work out the result twice, and JEI then asks
 * for it itself: the four before that are left out.
 */
public final class JeiGrindstone {
    private static Object filling;

    private JeiGrindstone() {
    }

    public static void filling(Object menu) {
        filling = menu;
    }

    public static void filled() {
        filling = null;
    }

    public static boolean isFilling(Object menu) {
        return filling == menu;
    }
}
