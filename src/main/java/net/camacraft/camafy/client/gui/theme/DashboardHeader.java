package net.camacraft.camafy.client.gui.theme;

import net.camacraft.camafy.client.cursor.CursorShapes;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The dashboard's header, shared by every dashboard of the pack so they look the same when the player goes from one to
 * another (since 0.1.146; the layout of CamaCraft Frontiers 0.1.18's faction dashboard, which draws through here too):
 * a {@value #HEIGHT}-pixel band with an accent stripe at its left, the title, a line under the title and a chip at the
 * right; a row of group titles along the band's bottom, the picked one underlined in the accent, with the pack's other
 * menus at the row's right end (each with an arrow: it opens another menu); and under the band a strip with the picked
 * group's own tabs, the open one filled and underlined, and room at its right end for one small button (refresh).
 *
 * <p>A screen lays the titles out with {@link #layout} whenever its size or its tab changes, draws them with
 * {@link #band} and {@link #titles}, finds what a click hit with {@link #hit}, and answers the mouse cursor's shape
 * with {@link #cursor}. Tab contents start at {@link #CONTENT_TOP}.
 */
public final class DashboardHeader {
    /** The band's height (the title, the line under it and the groups' row). */
    public static final int HEIGHT = 46;
    /** Where the tabs' strip under the band ends. */
    public static final int STRIP_BOTTOM = 61;
    /** Where a tab's content starts, below the strip. */
    public static final int CONTENT_TOP = 66;
    /** The room the strip keeps free at its right end for {@link #stripButtonX}'s button. */
    public static final int STRIP_BUTTON_ROOM = 22;
    public static final int TITLE_Y = 6, SUBTITLE_Y = 17, CHIP_Y = 5;
    private static final int ROW_Y = 28, ROW_TEXT_Y = 32;
    private static final int HOVER_TEXT = 0xFFC8C8D0, LINK_TEXT = 0xFF7E8296;

    private DashboardHeader() {}

    /** A group of tabs: its title in the band's row and the tabs (by index) its strip shows, in order. */
    public record Group(Component title, int[] tabs) {}

    /**
     * A title in the row or the strip: where it is, its label, and what a click on it does: a group ({@code group}
     * from 0), a tab ({@code tab} from 0) or another menu ({@code link} from 0); the other two are -1.
     */
    public record Hit(int x, int y, int w, int h, Component label, int group, int tab, int link, int textX, int textW) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /**
     * Lays out the titles: the groups from the row's left, the other menus at its right end (dropped from the left when
     * the row is full), and the picked group's tabs in the strip. When the strip's tabs don't fit, their padding shrinks
     * and then their titles are cut.
     *
     * @param tabTitles every tab's title, by tab index
     * @param links     the other menus' titles, in order (an arrow is added to each)
     */
    public static List<Hit> layout(Font font, int left, int top, int panelWidth, List<Group> groups, int pickedGroup,
                                   Component[] tabTitles, List<Component> links) {
        List<Hit> hits = new ArrayList<>();
        int rowY = top + ROW_Y, rowH = HEIGHT - ROW_Y;
        int x = left + 10;
        for (int g = 0; g < groups.size(); g++) {
            Component label = groups.get(g).title();
            int w = font.width(label);
            hits.add(new Hit(x - 5, rowY, w + 10, rowH, label, g, -1, -1, x, w));
            x += w + 16;
        }
        int rx = left + panelWidth - 10;
        for (int i = links.size() - 1; i >= 0; i--) {
            Component label = links.get(i).copy().append(" \u2197");
            int w = font.width(label);
            rx -= w;
            if (rx < x) break;
            hits.add(new Hit(rx - 5, rowY, w + 10, rowH, label, -1, -1, i, rx, w));
            rx -= 16;
        }
        if (pickedGroup < 0 || pickedGroup >= groups.size()) return hits;
        int[] tabs = groups.get(pickedGroup).tabs();
        if (tabs.length == 0) return hits;
        int stripY = top + HEIGHT + 3, stripH = STRIP_BOTTOM - HEIGHT - 5;
        int room = panelWidth - 20 - STRIP_BUTTON_ROOM;
        int titles = 0;
        for (int t : tabs) titles += font.width(tabTitles[t]);
        int pad = Mth.clamp((room - titles - 4 * (tabs.length - 1)) / (2 * tabs.length), 2, 8);
        int maxTitle = titles + tabs.length * (2 * pad + 4) > room ? Math.max(12, room / tabs.length - 2 * pad - 4) : Integer.MAX_VALUE;
        int sx = left + 8;
        for (int t : tabs) {
            Component label = tabTitles[t];
            int w = Math.min(font.width(label), maxTitle);
            hits.add(new Hit(sx, stripY, w + 2 * pad, stripH, label, -1, t, -1, sx + pad, w));
            sx += w + 2 * pad + 4;
        }
        return hits;
    }

    /** The band and the strip's background: the band's fill, the line under it, the accent stripe, the strip and its line. */
    public static void band(GuiGraphics g, int left, int top, int panelWidth, int accent) {
        DashboardTheme.header(g, left, top, panelWidth, HEIGHT, accent);
        g.fill(left, top + HEIGHT + 1, left + panelWidth, top + STRIP_BOTTOM, DashboardTheme.CARD_ALT);
        g.fill(left, top + STRIP_BOTTOM, left + panelWidth, top + STRIP_BOTTOM + 1, DashboardTheme.LINE);
    }

    /** The title, bold, cut to {@code room} pixels. */
    public static void title(GuiGraphics g, Font font, Component title, int left, int top, int room) {
        g.drawString(font, Language.getInstance().getVisualOrder(font.substrByWidth(title.copy().withStyle(ChatFormatting.BOLD), room)),
                left + 10, top + TITLE_Y, DashboardTheme.TEXT, false);
    }

    /** The line under the title, muted, cut to {@code room} pixels. */
    public static void subtitle(GuiGraphics g, Font font, Component line, int left, int top, int room) {
        g.drawString(font, Language.getInstance().getVisualOrder(font.substrByWidth(line, room)), left + 10, top + SUBTITLE_Y, DashboardTheme.MUTED, false);
    }

    /** The chip at the band's right; returns its left edge (the title and the line under it end before it). */
    public static int chip(GuiGraphics g, Font font, Component label, int left, int top, int panelWidth, int colour) {
        int w = DashboardTheme.chip(g, font, label, left + panelWidth - 8, top + CHIP_Y, colour);
        return left + panelWidth - 8 - w;
    }

    /**
     * The row's and the strip's titles. The picked group is underlined in the accent, the open tab filled and underlined;
     * the others light up under the mouse while {@code hoverable} (no dialog over the screen).
     */
    public static void titles(GuiGraphics g, Font font, List<Hit> hits, int top, int accent, int pickedGroup, int openTab,
                              int mouseX, int mouseY, boolean hoverable) {
        int firstLink = Integer.MAX_VALUE;
        for (Hit hit : hits) if (hit.link() >= 0) firstLink = Math.min(firstLink, hit.x());
        if (firstLink != Integer.MAX_VALUE) g.fill(firstLink - 6, top + 31, firstLink - 5, top + 41, DashboardTheme.LINE);
        for (Hit hit : hits) {
            boolean hover = hoverable && hit.contains(mouseX, mouseY);
            if (hit.group() >= 0) {
                boolean on = hit.group() == pickedGroup;
                g.drawString(font, hit.label(), hit.textX(), top + ROW_TEXT_Y, on ? DashboardTheme.TEXT : hover ? HOVER_TEXT : DashboardTheme.MUTED, false);
                if (on) g.fill(hit.textX() - 2, top + HEIGHT - 2, hit.textX() + hit.textW() + 2, top + HEIGHT, accent);
            } else if (hit.link() >= 0) {
                g.drawString(font, hit.label(), hit.textX(), top + ROW_TEXT_Y, hover ? HOVER_TEXT : LINK_TEXT, false);
            } else {
                boolean on = hit.tab() == openTab;
                if (on) g.fill(hit.x(), hit.y(), hit.x() + hit.w(), hit.y() + hit.h(), DashboardTheme.SELECTED);
                else if (hover) g.fill(hit.x(), hit.y(), hit.x() + hit.w(), hit.y() + hit.h(), DashboardTheme.HOVER);
                if (on) g.fill(hit.x(), hit.y() + hit.h() - 1, hit.x() + hit.w(), hit.y() + hit.h(), accent);
                String text = font.plainSubstrByWidth(hit.label().getString(), hit.textW());
                g.drawString(font, text, hit.textX(), hit.y() + 2, on ? DashboardTheme.TEXT : hover ? HOVER_TEXT : DashboardTheme.MUTED, false);
            }
        }
    }

    /** The title under the point, or null. */
    @Nullable
    public static Hit hit(List<Hit> hits, double mouseX, double mouseY) {
        for (Hit hit : hits) if (hit.contains(mouseX, mouseY)) return hit;
        return null;
    }

    /**
     * The mouse cursor over the titles (Camafy's {@code cursor_shapes}): a pointing hand over a title a click would
     * change something with (another group, another tab, another menu), null elsewhere.
     */
    @Nullable
    public static CursorShapes.Shape cursor(List<Hit> hits, double mouseX, double mouseY, int pickedGroup, int openTab) {
        Hit hit = hit(hits, mouseX, mouseY);
        if (hit == null) return null;
        boolean current = hit.group() >= 0 ? hit.group() == pickedGroup : hit.tab() >= 0 && hit.tab() == openTab;
        return current ? CursorShapes.Shape.ARROW : CursorShapes.Shape.HAND;
    }

    /** Where the strip's small button goes (x, y; 16 by 12). */
    public static int stripButtonX(int left, int panelWidth) {
        return left + panelWidth - STRIP_BUTTON_ROOM;
    }

    public static int stripButtonY(int top) {
        return top + HEIGHT + 3;
    }

    /** Lines describing the titles (for tests and the pack harness): kind, x, y, w, h, label. */
    public static List<String> describe(List<Hit> hits, String[] groupKeys, String[] tabKeys) {
        List<String> out = new ArrayList<>();
        for (Hit hit : hits) {
            String kind = hit.group() >= 0 ? "group:" + key(groupKeys, hit.group()) : hit.link() >= 0 ? "link:" + hit.link() : "tab:" + key(tabKeys, hit.tab());
            out.add(kind + " " + hit.x() + " " + hit.y() + " " + hit.w() + " " + hit.h() + " " + hit.label().getString());
        }
        return out;
    }

    private static String key(String[] keys, int i) {
        return keys != null && i >= 0 && i < keys.length ? keys[i] : Integer.toString(i);
    }
}
