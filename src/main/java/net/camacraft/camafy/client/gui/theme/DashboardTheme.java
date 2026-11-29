package net.camacraft.camafy.client.gui.theme;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * The CamaCraft dashboard look, shared by the pack's menus (CamaCraft Frontiers' faction dashboard, Camafy's ship menu):
 * a dark panel with a header band and an accent stripe, cards, flat buttons with a light edge on hover, muted labels.
 * The palette is Frontiers' {@code Theme}, so the menus read as one. Draw buttons with {@link ThemedButton} (or
 * {@link #button} from a mixin, as Frontiers does for OpenPAC's screens). Since 0.1.44.
 */
public final class DashboardTheme {
    public static final int BG = 0xF0121318;
    public static final int HEADER = 0xFF1A1C23;
    public static final int LINE = 0xFF2C2F3A;
    public static final int CARD = 0xFF1C1F27;
    public static final int CARD_ALT = 0xFF191B22;
    public static final int SELECTED = 0xFF2A3040;
    public static final int HOVER = 0xFF20232C;
    public static final int TEXT = 0xFFE8E8EC;
    public static final int MUTED = 0xFF9A9CA8;
    public static final int GOOD = 0xFF55D46A;
    public static final int BAD = 0xFFE0473C;
    public static final int WARN = 0xFFF2B233;
    public static final int ACCENT = 0xFF7FA2FF;

    public static final int FIELD = 0xFF0F1014;
    public static final int FIELD_EDGE = 0xFF3A3F4E;
    public static final int FIELD_EDGE_FOCUSED = 0xFFB8C0D8;

    private static final int BUTTON = 0xFF262A34;
    private static final int BUTTON_HOVER = 0xFF323848;
    private static final int BUTTON_OFF = 0xFF1A1C22;
    private static final int BUTTON_SELECTED = 0xFF30406A;
    private static final int EDGE = 0xFF3A3F4E;
    private static final int EDGE_HOVER = 0xFFB8C0D8;

    private DashboardTheme() {}

    /** A flat button: dark fill, a light edge and lighter fill on hover or focus, dimmed when inactive. */
    public static void button(GuiGraphics g, AbstractButton button, float alpha) {
        button(g, button, alpha, false);
    }

    /** As {@link #button(GuiGraphics, AbstractButton, float)}; {@code selected} fills it with the accent (a chosen segment). */
    public static void button(GuiGraphics g, AbstractButton button, float alpha, boolean selected) {
        button(g, button, alpha, selected, false);
    }

    /**
     * As {@link #button(GuiGraphics, AbstractButton, float, boolean)}; {@code primary} (Camafy 0.1.137) edges it with the
     * accent and leaves its fill as any button's, so the button a screen suggests never looks hovered or chosen.
     */
    public static void button(GuiGraphics g, AbstractButton button, float alpha, boolean selected, boolean primary) {
        Font font = Minecraft.getInstance().font;
        int x = button.getX(), y = button.getY(), w = button.getWidth(), h = button.getHeight();
        boolean hot = button.active && lit(button);
        int a = Math.round(alpha * 255) << 24;
        int fill = selected ? BUTTON_SELECTED : hot ? BUTTON_HOVER : button.active ? BUTTON : BUTTON_OFF;
        g.fill(x, y, x + w, y + h, fill & 0x00FFFFFF | a);
        int edge = (selected || primary && button.active && !hot ? ACCENT : hot ? EDGE_HOVER : EDGE) & 0x00FFFFFF | a;
        g.fill(x, y, x + w, y + 1, edge);
        g.fill(x, y + h - 1, x + w, y + h, edge);
        g.fill(x, y, x + 1, y + h, edge);
        g.fill(x + w - 1, y, x + w, y + h, edge);
        int text = button.active ? (hot || selected ? 0xFFFFFF : 0xE0E0E6) : 0x6A6C78;
        button.renderString(g, font, text | a);
    }

    /**
     * Whether a widget is drawn lit (Camafy 0.1.137): under the pointer, or focused while the player moves through the
     * screen with the keyboard (Tab or the arrows). A widget focused by a click, or given the focus when a screen opens
     * or comes back, stays unlit until the keyboard moves, as the game does from 1.20.2.
     */
    public static boolean lit(AbstractWidget widget) {
        return widget.isHovered() || widget.isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
    }

    /** The panel: an edge line around a dark fill. */
    public static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, LINE);
        g.fill(x, y, x + w, y + h, BG);
    }

    /** The header band across a panel's top, a line under it and the accent stripe at its left. */
    public static void header(GuiGraphics g, int x, int y, int w, int h, int accent) {
        g.fill(x, y, x + w, y + h, HEADER);
        g.fill(x, y + h, x + w, y + h + 1, LINE);
        g.fill(x, y, x + 3, y + h, accent);
    }

    /** A card: a slightly lighter block with a line along its top. */
    public static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, CARD);
        g.fill(x, y, x + w, y + 1, LINE);
    }

    /** A chip: tinted fill with an accent underline and its label. Returns its width. */
    public static int chip(GuiGraphics g, Font font, Component label, int rightX, int y, int colour) {
        int w = font.width(label) + 12;
        int x = rightX - w;
        g.fill(x, y, x + w, y + 16, (colour & 0x00FFFFFF) | 0x40000000);
        g.fill(x, y + 15, x + w, y + 16, colour);
        g.drawString(font, label, x + 6, y + 4, colour, false);
        return w;
    }

    /** The frame of an edit box drawn without its own border. */
    public static void field(GuiGraphics g, EditBox box) {
        int x = box.getX() - 4, y = box.getY() - 4, w = box.getWidth() + 6, h = box.getHeight() + 6;
        g.fill(x, y, x + w, y + h, box.isFocused() ? FIELD_EDGE_FOCUSED : FIELD_EDGE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, FIELD);
    }

    /** Text wrapped to {@code w}, at most {@code maxLines} lines 10 pixels apart. Returns the lines drawn. */
    public static int wrapped(GuiGraphics g, Font font, Component text, int x, int y, int w, int maxLines, int colour) {
        List<FormattedCharSequence> lines = font.split(text, Math.max(20, w));
        int n = Math.min(maxLines, lines.size());
        for (int i = 0; i < n; i++) g.drawString(font, lines.get(i), x, y + i * 10, colour, false);
        return n;
    }

    /** "now", "45s", "12m", "3h", "2d". */
    public static String duration(long millis) {
        long s = Math.max(0, millis / 1000);
        if (s < 5) return "now";
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m";
        if (s < 86_400) return (s / 3600) + "h";
        return (s / 86_400) + "d";
    }
}
