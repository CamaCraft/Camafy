package net.camacraft.camafy.client.compat.flerovium;

import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * A Backported Spears spear drawn once wherever its icon is drawn (inventory slots, the hotbar, the offhand slot, a
 * carried stack, JEI, the ground, item frames), with Flerovium in the pack (0.1.107, made robust in 0.1.108; switch
 * {@code -Dcamafy.spearIconRepair=false}; only with Flerovium 1.2 and Backported Spears 1.4).
 *
 * <p>Backported Spears gives a spear two pictures: a short icon for menus, the ground and item frames, and a long
 * spear in the hand. Its model always resolves to the long one, and its {@code @WrapOperation} on the
 * {@code renderModelLists} call in {@code ItemRenderer.render} passes the icon model instead in those three contexts.
 * Flerovium's {@code @ModifyArg} on the same call's model draws a plain model's quads itself, straight into the vertex
 * buffer, and hands the call a dummy that draws nothing. Both ran: Flerovium drew the long spear from the argument it
 * was given, and Backported Spears' wrap, which never looks at the argument, then drew the icon.</p>
 *
 * <p>The repair: the item {@code ItemRenderer.render} is drawing is noted at its head; while that item is a spear in a
 * context where Backported Spears draws the icon, Flerovium's fast draw ({@code FastSimpleBakedModelRenderer.render})
 * does nothing, and the icon is drawn the usual way. The note is cleared at the method's return when it is still that
 * stack's, and simply replaced at the next head otherwise: other mods cancel {@code render} at its head (Platform, for
 * Vanilla Backport's spawn eggs), so a return is not always reached. 0.1.107 counted heads against returns, and every
 * cancelled render left the count one higher, until a screen full of spawn eggs (JEI's list) turned the repair off for
 * the rest of the session.</p>
 */
public final class SpearIcons {
    private static final String SPEAR_ITEM = "com.notunanancyowen.spears.items.SpearItem";
    private static Class<?> spearItem;
    private static boolean looked;
    private static volatile boolean enabled = !"false".equals(System.getProperty("camafy.spearIconRepair"));
    /** The stack {@code ItemRenderer.render} was last asked to draw, and whether it is a spear drawn as its icon. */
    private static ItemStack current;
    private static boolean currentSwapped;
    /** Counts for tests: renders begun, renders that reached a return, fast draws stood down. */
    public static long heads;
    public static long returns;
    public static long stoodDown;

    private SpearIcons() {}

    /** Turns the repair off or on while the game runs (for an A/B in a test). */
    public static void setEnabled(boolean on) {
        enabled = on;
    }

    /** At the head of {@code ItemRenderer.render}. Render thread. */
    public static void enter(ItemStack stack, ItemDisplayContext context) {
        heads++;
        current = stack;
        currentSwapped = enabled
                && (context == ItemDisplayContext.GUI || context == ItemDisplayContext.GROUND || context == ItemDisplayContext.FIXED)
                && isSpear(stack);
    }

    /** At each return of {@code ItemRenderer.render}: the note is cleared if it is still this stack's. */
    public static void exit(ItemStack stack) {
        returns++;
        if (current == stack) {
            current = null;
            currentSwapped = false;
        }
    }

    /** Whether Flerovium's fast draw, asked now, would draw a spear whose icon Backported Spears draws instead. */
    public static boolean standDown() {
        if (!currentSwapped) return false;
        stoodDown++;
        return true;
    }

    private static boolean isSpear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (!looked) {
            looked = true;
            try {
                spearItem = Class.forName(SPEAR_ITEM, false, SpearIcons.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError e) {
                spearItem = null;
            }
        }
        return spearItem != null && spearItem.isInstance(stack.getItem());
    }
}
