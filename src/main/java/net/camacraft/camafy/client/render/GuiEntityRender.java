package net.camacraft.camafy.client.render;

/**
 * Whether an entity is being drawn as a GUI portrait right now: the inventory paper doll, the
 * creative inventory's, a horse or llama screen's, and every modded screen that draws an entity
 * through {@code InventoryScreen.renderEntityInInventory} (Camafy's client mixin sets it around
 * that method).
 *
 * <p>A portrait is drawn upright in its own little frame. Anything that turns an entity's MODEL
 * in the world must stand down while this is set, or the doll tilts out of its box and over the
 * rest of the screen: Gravity Unbound's gravity frames check it, and Camafy itself undoes
 * Valkyrien Skies' seat and ship transform for portraits (a player seated on a rotated ship).
 *
 * <p>Render thread only. Nested portraits are counted, and the count is cleared at the start of
 * every frame, so an exception thrown mid-portrait can't leave it set.
 *
 * @since 0.1.3
 */
public final class GuiEntityRender {
    private static int depth;

    private GuiEntityRender() {}

    /** True while a GUI portrait of an entity is being drawn. */
    public static boolean active() {
        return depth > 0;
    }

    /** Called by Camafy's mixin as a portrait starts. */
    public static void begin() {
        depth++;
    }

    /** Called by Camafy's mixin as a portrait ends. */
    public static void end() {
        if (depth > 0) depth--;
    }

    /** Clears the count at the start of a frame (a portrait never spans frames). */
    public static void resetFrame() {
        depth = 0;
    }
}
