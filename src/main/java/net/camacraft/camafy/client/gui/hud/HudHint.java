package net.camacraft.camafy.client.gui.hud;

import net.camacraft.camafy.client.anim.Blink;
import net.camacraft.camafy.util.color.Argb;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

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

    private HudHint() {}

    public static void draw(GuiGraphics graphics, Component text, int color) {
        graphics.drawCenteredString(Minecraft.getInstance().font, text,
                graphics.guiWidth() / 2, graphics.guiHeight() - OFFSET_FROM_BOTTOM, color);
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
