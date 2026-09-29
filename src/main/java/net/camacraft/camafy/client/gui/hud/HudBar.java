package net.camacraft.camafy.client.gui.hud;

import net.camacraft.camafy.util.color.Argb;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Drawing for 182 x 5 bars in the XP bar's style, the maths each mod used to carry its own copy
 * of. Every method reproduces an existing bar exactly, down to how widths are rounded, so a bar
 * moved onto this draws the same pixels as before. Usually drawn at the position
 * {@link XpBarSlot} hands a claim, but any position works.
 *
 * <p>Order is the caller's, as it always was: background, then {@link #cap}, then the fill, then
 * {@link #marker}s. {@link #draw} does the usual background-then-fill.
 */
public final class HudBar {
    public static final int WIDTH = XpBarSlot.WIDTH;
    public static final int HEIGHT = XpBarSlot.HEIGHT;
    /** Vanilla's HUD atlas: the XP bar is at v=64/69, the horse jump meter at v=84/89. */
    public static final ResourceLocation ICONS = ResourceLocation.withDefaultNamespace("textures/gui/icons.png");
    /** How far {@link Style#XP_BEVEL}'s top row is brightened and its bottom row darkened. */
    public static final float BEVEL = 0.45F;
    /** Background of a {@link Style#FLAT} bar. */
    public static final int FLAT_TRACK = 0x80000000;

    private HudBar() {}

    public enum Style {
        /**
         * The empty XP bar from the atlas, filled with a flat colour given the sprites' 3D look: a
         * highlight top row ({@code Argb.brighten(c, 0.45)}), three rows of the colour, a shadow
         * bottom row ({@code Argb.darken(c, 0.45)}). Fill width is {@code round(fraction * 182)}.
         * Better Toss's and Nice Catch's bars.
         */
        XP_BEVEL,
        /**
         * Vanilla's horse jump meter, off the atlas, as {@code Gui.renderJumpMeter} draws it; the
         * colour is ignored. Fill width is {@code (int) (fraction * 183)}: the extra pixel is
         * vanilla's own, and is what lets a full bar reach the end of its frame. MKW's charge jump.
         */
        JUMP_TEXTURE,
        /**
         * A translucent black track ({@link #FLAT_TRACK}) and a solid fill, for bars that shouldn't
         * pass for vanilla's. Fill width is {@code round(fraction * 182)}.
         */
        FLAT
    }

    /** Background, then the fill. */
    public static void draw(GuiGraphics graphics, int x, int y, float fraction, int color, Style style) {
        background(graphics, x, y, style);
        fill(graphics, x, y, fraction, color, style);
    }

    /** The empty bar. */
    public static void background(GuiGraphics graphics, int x, int y, Style style) {
        switch (style) {
            case XP_BEVEL -> graphics.blit(ICONS, x, y, 0, 64, WIDTH, HEIGHT);
            case JUMP_TEXTURE -> graphics.blit(ICONS, x, y, 0, 84, WIDTH, HEIGHT);
            case FLAT -> graphics.fill(x, y, x + WIDTH, y + HEIGHT, FLAT_TRACK);
        }
    }

    /** The filled part; {@code fraction} is clamped to [0, 1] and nothing is drawn at zero width. */
    public static void fill(GuiGraphics graphics, int x, int y, float fraction, int color, Style style) {
        int width = fillWidth(fraction, style);
        if (width <= 0) return;
        switch (style) {
            case XP_BEVEL -> {
                graphics.fill(x, y, x + width, y + 1, Argb.brighten(color, BEVEL));
                graphics.fill(x, y + 1, x + width, y + 4, color);
                graphics.fill(x, y + 4, x + width, y + 5, Argb.darken(color, BEVEL));
            }
            case JUMP_TEXTURE -> graphics.blit(ICONS, x, y, 0, 89, width, HEIGHT);
            case FLAT -> graphics.fill(x, y, x + width, y + HEIGHT, color);
        }
    }

    /** How many pixels {@link #fill} covers for this fraction and style. */
    public static int fillWidth(float fraction, Style style) {
        float f = Mth.clamp(fraction, 0.0F, 1.0F);
        return style == Style.JUMP_TEXTURE ? (int) (f * (WIDTH + 1)) : Math.round(f * (float) WIDTH);
    }

    /**
     * Marks the part of the bar that can't be reached: everything right of {@code reach} is
     * shaded ({@code 0x60000000}) and a 1px edge in {@code Argb.darken(color, 0.2)} sits at the
     * limit. Nothing is drawn when {@code reach >= 1}. Draw it before the fill, which then covers
     * the edge once it gets there. Better Toss's heavy-stack cap.
     */
    public static void cap(GuiGraphics graphics, int x, int y, float reach, int color) {
        if (reach >= 1.0F) return;
        int capX = x + Math.round(reach * (float) WIDTH);
        graphics.fill(capX, y, x + WIDTH, y + HEIGHT, 0x60000000);
        graphics.fill(capX, y, capX + 1, y + HEIGHT, Argb.darken(color, 0.2F));
    }

    /**
     * A full-height tick {@code width} pixels wide at {@code fraction} of the bar, pulled left so
     * a tick at the very end stays inside the frame. Drawn with {@code RenderType.guiOverlay()}
     * (no depth test), so it sits on top whatever was drawn before it. MKW's tier marks.
     */
    public static void marker(GuiGraphics graphics, int x, int y, float fraction, int width, int color) {
        int px = Math.min(x + (int) (fraction * WIDTH), x + WIDTH - width);
        graphics.fill(RenderType.guiOverlay(), px, y, px + width, y + HEIGHT, color);
    }

    /**
     * A sideways shake in whole pixels, {@code round(sin(t * frequency) * amplitude)}; add it to x.
     * A strained charge's shiver ({@code client.charge.ChargeBar.tremble}) is
     * {@code jitter(holdTicks, 1.9, 1.5, strain)}.
     */
    public static int jitter(double t, double frequency, double amplitude) {
        return (int) Math.round(Math.sin(t * frequency) * amplitude);
    }

    /** {@code round(sin(t * frequency) * amplitude * scale)}, multiplied in that order. */
    public static int jitter(double t, double frequency, double amplitude, double scale) {
        return (int) Math.round(Math.sin(t * frequency) * amplitude * scale);
    }

    /**
     * {@link #jitter(double, double, double)} with Minecraft's table sine in float, which rounds
     * differently on a few frames. Nice Catch's running-fish shake is
     * {@code jitterFast(fightTicks + partialTick, 1.9F, 1.5F)}.
     */
    public static int jitterFast(float t, float frequency, float amplitude) {
        return Math.round(Mth.sin(t * frequency) * amplitude);
    }
}
