package net.camacraft.camafy.client.gui.hud;

import net.camacraft.camafy.client.anim.Blink;
import net.camacraft.camafy.util.color.Argb;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;

/**
 * The one-line coaching text that goes with a bar in the XP slot ("hold to charge", "let go to
 * throw"). It is drawn centred where vanilla's actionbar text sits, well above the hotbar, so it
 * never covers hearts or hunger; the same spot Better Toss and Nice Catch used.
 *
 * <p>Note the font's rule: a colour whose alpha is below {@link Argb#MIN_FONT_ALPHA} (including a
 * plain {@code 0xRRGGBB}) is drawn fully opaque. Use {@link #draw(GuiGraphics, Component, int, float)}
 * to fade a hint out.
 */
public final class HudHint {
    /** The hint's baseline sits this far above the bottom of the screen. */
    public static final int OFFSET_FROM_BOTTOM = 68;
    /** How far the hint moves up while vanilla's actionbar message (which uses the same line) shows. */
    public static final int ACTIONBAR_LIFT = 12;

    // Gui.overlayMessageTime (protected): the actionbar message's remaining ticks.
    private static final Field OVERLAY_MESSAGE_TIME = findOverlayTime();

    private HudHint() {}

    public static void draw(GuiGraphics graphics, Component text, int color) {
        graphics.drawCenteredString(Minecraft.getInstance().font, text,
                graphics.guiWidth() / 2, y(graphics), color);
    }

    /** The hint's y: its usual line, or one line higher while an actionbar message is showing. */
    public static int y(GuiGraphics graphics) {
        int y = graphics.guiHeight() - OFFSET_FROM_BOTTOM;
        return actionbarShowing() ? y - ACTIONBAR_LIFT : y;
    }

    private static boolean actionbarShowing() {
        if (OVERLAY_MESSAGE_TIME == null) return false;
        try {
            return OVERLAY_MESSAGE_TIME.getInt(Minecraft.getInstance().gui) > 0;
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    private static Field findOverlayTime() {
        try {
            return ObfuscationReflectionHelper.findField(Gui.class, "f_92991_");
        } catch (Throwable t) {
            return null;
        }
    }

    /** Draws only while {@code blink} is on at {@code ticks}, for hints that flash for attention. */
    public static void draw(GuiGraphics graphics, Component text, int color, Blink blink, int ticks) {
        if (blink.on(ticks)) draw(graphics, text, color);
    }

    /**
     * Draws {@code color} at {@code alpha} (0 to 1) of its own alpha, and not at all once that is too
     * faint for the font to draw faintly.
     */
    public static void draw(GuiGraphics graphics, Component text, int color, float alpha) {
        // Start from the alpha the font would really have drawn.
        int base = Argb.fontVisible(color) ? color : Argb.opaque(color);
        int faded = Argb.fade(base, alpha);
        if (Argb.fontVisible(faded)) draw(graphics, text, faded);
    }
}
