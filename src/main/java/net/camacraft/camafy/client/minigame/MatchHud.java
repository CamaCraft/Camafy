package net.camacraft.camafy.client.minigame;

import net.camacraft.camafy.minigame.ui.MatchUi;
import net.camacraft.camafy.util.color.Argb;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.client.gui.overlay.ForgeGui;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws what a match has put on the HUD ({@link MatchUiClient}): the widgets at their anchors, the banner, the line
 * under the crosshair, and the waypoints behind them.
 *
 * <p>Where things go. Everything is in GUI pixels, so it follows the GUI scale. Widgets that share an anchor stack
 * away from it. The top row starts under the boss bars that are showing, the top right corner under the status
 * effect icons, the bottom row above the hearts, the food and the line the game writes above the hotbar. Nothing is
 * drawn in the experience bar's place except a bar the server anchored there, and that one goes through
 * {@code XpBarSlot} like every other bar. The overlay is hidden with the rest of the HUD (F1) and while the debug
 * screen is open.
 *
 * <p>The sidebar scoreboard keeps its place: its rectangle is worked out as the game lays it out (the same
 * objective, rows and widths), the right side's stack starts under it, and a widget of any anchor that would
 * still lie over it is moved past it the way its anchor stacks, or beside it where that would leave the screen.
 *
 * <p>Nothing here blinks or lights the screen up: a banner slides in and fades, a timer that runs low changes
 * colour once, a cooldown is a cover that shrinks.
 */
final class MatchHud {
    private static final int PANEL = 0x90000000;
    private static final int PAD = 3;
    private static final int GAP = 3;
    private static final int EDGE = 4;
    private static final int SLOT = 18;
    private static final int BAR_WIDTH = 100;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int DIM = 0xFFD8D8D8;
    private static final int LOW = 0xFFFF5555;
    private static final int UNSET = Integer.MIN_VALUE;

    /** Where each widget was drawn: x, y, width, height and the frame it was drawn in (for tests and for a look from outside). */
    private static final Map<String, int[]> RECTS = new HashMap<>();
    private static int frame;
    /** The sidebar scoreboard's rectangle as last worked out (left, top, right, bottom), and what it was worked out for. */
    @Nullable private static int[] sidebar;
    private static int sidebarClock = -1, sidebarWidth, sidebarHeight;

    /** Boss bars drawn so far in the frame {@link #bossFrame} stands for (the game draws them before this overlay). */
    private static int bossBars;
    /** Each frame's GUI pass has a GuiGraphics of its own: the count starts over with it. */
    private static GuiGraphics bossFrame;

    private MatchHud() {}

    static void bossBarDrawn(GuiGraphics frame) {
        if (frame != bossFrame) {
            bossFrame = frame;
            bossBars = 0;
        }
        bossBars++;
    }

    static float fraction(MatchUi.Widget bar) {
        return Mth.clamp(bar.max() > 0.0F ? bar.value() / bar.max() : bar.value(), 0.0F, 1.0F);
    }

    /** A short text the way the game writes the experience level: the colour over a black outline, centred. */
    static void outlined(GuiGraphics g, String text, int centreX, int y, int color) {
        Font font = Minecraft.getInstance().font;
        int x = centreX - font.width(text) / 2;
        g.drawString(font, text, x + 1, y, 0xFF000000, false);
        g.drawString(font, text, x - 1, y, 0xFF000000, false);
        g.drawString(font, text, x, y + 1, 0xFF000000, false);
        g.drawString(font, text, x, y - 1, 0xFF000000, false);
        g.drawString(font, text, x, y, color, false);
    }

    static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        if (!MatchUiClient.active()) return;
        int bars = g == bossFrame ? bossBars : 0;
        Minecraft mc = gui.getMinecraft();
        Font font = mc.font;
        float partial = mc.isPaused() ? 0.0F : partialTick;
        frame++;
        Layout layout = new Layout(mc, gui, width, height, bars, sidebar(mc, font, width, height));

        MatchWaypoints.render(g, font, partial, width, height);

        MatchUi.Widget bannerPlace = null;
        for (MatchUiClient.Shown shown : MatchUiClient.WIDGETS.values()) {
            MatchUi.Widget w = shown.widget();
            if (w.kind() == MatchUi.Kind.BANNER) {
                bannerPlace = w;
                continue;
            }
            if (w.kind() == MatchUi.Kind.BAR && w.anchor() == MatchUi.Anchor.XP_BAR) continue;   // drawn in the experience bar's slot
            Painter painter = painter(font, shown, partial);
            if (painter == null || painter.width <= 0 || painter.height <= 0) continue;
            draw(g, layout, w.id(), w.anchor(), w.dx(), w.dy(), w.scale(), painter);
        }

        MatchUiClient.BannerState banner = MatchUiClient.banner;
        if (banner != null) banner(g, font, layout, banner, bannerPlace, partial);
        MatchUiClient.HintState hint = MatchUiClient.hint;
        if (hint != null) hint(g, font, hint, partial, width, height);
    }

    // ----------------------------------------------------------------- sidebar

    /**
     * The rectangle the game draws the sidebar scoreboard in (left, top, right, bottom), or null when there is none:
     * the objective the game would pick (the one for the player's team colour, else the sidebar's), its rows that are
     * shown (no hidden owners, fifteen at most), as wide as its widest row or its title, on the right edge around the
     * middle of the screen. Worked out once a tick, not once a frame.
     */
    @Nullable
    private static int[] sidebar(Minecraft mc, Font font, int width, int height) {
        int clock = MatchUiClient.clock();
        if (clock == sidebarClock && width == sidebarWidth && height == sidebarHeight) return sidebar;
        sidebarClock = clock;
        sidebarWidth = width;
        sidebarHeight = height;
        sidebar = null;
        if (mc.level == null || mc.player == null) return null;
        Scoreboard scoreboard = mc.level.getScoreboard();
        Objective objective = null;
        PlayerTeam team = scoreboard.getPlayersTeam(mc.player.getScoreboardName());
        if (team != null) {
            int slot = team.getColor().getId();
            if (slot >= 0) objective = scoreboard.getDisplayObjective(3 + slot);
        }
        if (objective == null) objective = scoreboard.getDisplayObjective(1);
        if (objective == null) return null;
        List<Score> shown = new ArrayList<>();
        for (Score score : scoreboard.getPlayerScores(objective)) {
            if (score.getOwner() != null && !score.getOwner().startsWith("#")) shown.add(score);
        }
        int widest = font.width(objective.getDisplayName());
        int colon = font.width(": ");
        int rows = 0;
        for (int i = Math.max(0, shown.size() - 15); i < shown.size(); i++) {
            Score score = shown.get(i);
            Component name = PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(score.getOwner()), Component.literal(score.getOwner()));
            widest = Math.max(widest, font.width(name) + colon + font.width(Integer.toString(score.getScore())));
            rows++;
        }
        int bottom = height / 2 + rows * 9 / 3;
        sidebar = new int[] {width - widest - 5, bottom - rows * 9 - 10, width - 1, bottom};
        return sidebar;
    }

    /** Where the widgets of the last frame were drawn, by id, as {@code x y width height} in GUI pixels. */
    static Map<String, String> rects() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, int[]> e : RECTS.entrySet()) {
            int[] r = e.getValue();
            if (r[4] == frame) out.put(e.getKey(), r[0] + " " + r[1] + " " + r[2] + " " + r[3]);
        }
        return out;
    }

    /** The sidebar scoreboard's rectangle as the widgets were last laid out around it, as {@code x y width height}; empty for none. */
    static String sidebarRect() {
        int[] r = sidebar;
        return r == null ? "" : r[0] + " " + r[1] + " " + (r[2] - r[0]) + " " + (r[3] - r[1]);
    }

    static void forget() {
        RECTS.clear();
        sidebar = null;
        sidebarClock = -1;
    }

    // ------------------------------------------------------------------ layout

    /** Where the next widget of each anchor goes. */
    private static final class Layout {
        final int width, height;
        private final int[] cursor = new int[MatchUi.Anchor.values().length];
        private final int top, topRight, bottom;
        /** The sidebar scoreboard's rectangle (left, top, right, bottom), or null. */
        @Nullable private final int[] sidebar;

        Layout(Minecraft mc, ForgeGui gui, int width, int height, int bossBars, @Nullable int[] sidebar) {
            this.width = width;
            this.height = height;
            this.sidebar = sidebar;
            java.util.Arrays.fill(cursor, UNSET);
            top = bossBars <= 0 ? EDGE : 19 * bossBars + 4;
            int effects = 0;
            if (mc.player != null) {
                for (MobEffectInstance effect : mc.player.getActiveEffects()) {
                    if (effect.showIcon()) effects = Math.max(effects, effect.getEffect().isBeneficial() ? 26 : 52);
                }
            }
            topRight = EDGE + effects;
            // above the status bars, and above the line the game writes over the hotbar (the held item's name, the action bar)
            bottom = Math.min(height - 78, height - Math.max(gui.leftHeight, gui.rightHeight) - 4);
        }

        boolean upward(MatchUi.Anchor anchor) {
            return switch (anchor) {
                case BOTTOM_LEFT, BOTTOM, BOTTOM_RIGHT, HOTBAR_LEFT, HOTBAR_RIGHT, XP_BAR -> true;
                default -> false;
            };
        }

        private int start(MatchUi.Anchor anchor) {
            return switch (anchor) {
                case TOP_LEFT -> EDGE;
                case TOP -> top;
                case TOP_RIGHT -> topRight;
                case LEFT -> Math.round(height * 0.3F);
                // the sidebar scoreboard sits at the right edge around the middle: the right side's stack starts under it
                case RIGHT -> sidebar != null ? sidebar[3] + GAP : Math.round(height * 0.3F);
                case CENTER -> height / 2 + 24;
                case BOTTOM_LEFT, BOTTOM_RIGHT -> height - EDGE;
                case BOTTOM, XP_BAR -> bottom;
                case HOTBAR_LEFT, HOTBAR_RIGHT -> height - 2;
            };
        }

        /**
         * The top left corner for a box of this size at the anchor with its offset, moving the anchor's cursor on.
         * A box that would lie over the sidebar scoreboard goes past it the way the anchor stacks (and the anchor's
         * later boxes follow), or beside it where that would leave the screen.
         */
        int[] place(MatchUi.Anchor anchor, int boxWidth, int boxHeight, int dx, int dy) {
            int x = x(anchor, boxWidth) + dx;
            int at = cursor[anchor.ordinal()];
            if (at == UNSET) at = start(anchor);
            boolean up = upward(anchor);
            int y = (up ? at - boxHeight : at) + dy;
            int[] bar = sidebar;
            if (bar != null && x < bar[2] && x + boxWidth > bar[0] && y < bar[3] && y + boxHeight > bar[1]) {
                if (!up && bar[3] + GAP + boxHeight <= height - EDGE) {
                    y = bar[3] + GAP;
                    at = y - dy;
                } else if (up && bar[1] - GAP - boxHeight >= EDGE) {
                    y = bar[1] - GAP - boxHeight;
                    at = y + boxHeight - dy;
                } else {
                    x = bar[0] - GAP - boxWidth;
                }
            }
            cursor[anchor.ordinal()] = up ? at - boxHeight - GAP : at + boxHeight + GAP;
            return new int[] {x, y};
        }

        int x(MatchUi.Anchor anchor, int boxWidth) {
            return switch (anchor) {
                case TOP_LEFT, LEFT, BOTTOM_LEFT -> EDGE;
                case TOP, CENTER, BOTTOM, XP_BAR -> (width - boxWidth) / 2;
                case TOP_RIGHT, RIGHT, BOTTOM_RIGHT -> width - EDGE - boxWidth;
                // clear of the off-hand slot on one side and the attack indicator on the other
                case HOTBAR_LEFT -> width / 2 - 91 - 32 - boxWidth;
                case HOTBAR_RIGHT -> width / 2 + 91 + 28;
            };
        }
    }

    /** A widget measured, with what draws it at the origin. */
    private static final class Painter {
        final int width, height;
        final Body body;

        Painter(int width, int height, Body body) {
            this.width = width;
            this.height = height;
            this.body = body;
        }
    }

    @FunctionalInterface
    private interface Body {
        void paint(GuiGraphics g, int width, int height);
    }

    /** Draws a widget at its anchor; {@code id} (null for the banner) is what its rectangle is remembered under. */
    private static void draw(GuiGraphics g, Layout layout, @Nullable String id, MatchUi.Anchor anchor, int dx, int dy, float scale, Painter painter) {
        float s = scale <= 0.0F ? 1.0F : scale;
        int w = Math.round(painter.width * s), h = Math.round(painter.height * s);
        int[] at = layout.place(anchor, w, h, dx, dy);
        int x = at[0], y = at[1];
        if (id != null) {
            int[] rect = RECTS.computeIfAbsent(id, k -> new int[5]);
            rect[0] = x;
            rect[1] = y;
            rect[2] = w;
            rect[3] = h;
            rect[4] = frame;
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        if (s != 1.0F) g.pose().scale(s, s, 1.0F);
        painter.body.paint(g, painter.width, painter.height);
        g.pose().popPose();
    }

    private static boolean rightSide(MatchUi.Anchor anchor) {
        return anchor == MatchUi.Anchor.TOP_RIGHT || anchor == MatchUi.Anchor.RIGHT || anchor == MatchUi.Anchor.BOTTOM_RIGHT;
    }

    private static boolean leftSide(MatchUi.Anchor anchor) {
        return anchor == MatchUi.Anchor.TOP_LEFT || anchor == MatchUi.Anchor.LEFT || anchor == MatchUi.Anchor.BOTTOM_LEFT
                || anchor == MatchUi.Anchor.HOTBAR_RIGHT;
    }

    private static void panel(GuiGraphics g, MatchUi.Widget w, int width, int height) {
        if ((w.flags() & MatchUi.FLAG_NO_PANEL) != 0) return;
        g.fill(0, 0, width, height, PANEL);
        g.fill(0, 0, 2, height, 0xFF000000 | w.color());
    }

    // ----------------------------------------------------------------- widgets

    private static Painter painter(Font font, MatchUiClient.Shown shown, float partial) {
        MatchUi.Widget w = shown.widget();
        return switch (w.kind()) {
            case OBJECTIVE -> objective(font, w);
            case TIMER -> timer(font, shown, partial);
            case BAR -> bar(font, w);
            case SCORE -> score(font, w);
            case ICON_ROW -> icons(font, w, partial);
            case KILL_FEED -> feed(font, w, partial);
            case BANNER -> null;
        };
    }

    private static Painter objective(Font font, MatchUi.Widget w) {
        boolean titled = !w.title().isEmpty();
        int widest = titled ? font.width(w.title()) : 0;
        for (String line : w.lines()) widest = Math.max(widest, font.width(line));
        if (widest == 0) return null;
        int width = widest + PAD * 2 + 3;
        int height = PAD * 2 + (titled ? 10 : 0) + w.lines().size() * 9 - (titled && w.lines().isEmpty() ? 1 : 0);
        return new Painter(width, height, (g, bw, bh) -> {
            panel(g, w, bw, bh);
            int y = PAD;
            if (titled) {
                g.drawString(font, w.title(), PAD + 3, y, TEXT, true);
                y += 10;
            }
            for (String line : w.lines()) {
                g.drawString(font, line, PAD + 3, y, DIM, true);
                y += 9;
            }
        });
    }

    private static String clockText(float seconds, float rate) {
        // a countdown shows a second until it is over, as the server's own m:ss does
        int whole = rate < 0.0F ? Mth.ceil(seconds - 0.001F) : rate > 0.0F ? Mth.floor(seconds + 0.001F) : Math.round(seconds);
        whole = Math.max(0, whole);
        int hours = whole / 3600, minutes = (whole % 3600) / 60, secs = whole % 60;
        if (hours > 0) return hours + ":" + (minutes < 10 ? "0" : "") + minutes + ":" + (secs < 10 ? "0" : "") + secs;
        return minutes + ":" + (secs < 10 ? "0" : "") + secs;
    }

    private static Painter timer(Font font, MatchUiClient.Shown shown, float partial) {
        MatchUi.Widget w = shown.widget();
        float seconds = MatchUiClient.timerSeconds(shown, partial);
        String time = clockText(seconds, w.rate());
        boolean low = w.max() > 0.0F && seconds <= w.max();
        int labelWidth = w.title().isEmpty() ? 0 : font.width(w.title()) + 6;
        // as wide as the widest time of that many digits, so the panel does not shiver as the digits change
        int timeWidth = Math.max(font.width(time), font.width("0:00"));
        int width = labelWidth + timeWidth + PAD * 2 + 3;
        return new Painter(width, 9 + PAD * 2, (g, bw, bh) -> {
            panel(g, w, bw, bh);
            if (labelWidth > 0) g.drawString(font, w.title(), PAD + 3, PAD, DIM, true);
            g.drawString(font, time, bw - PAD - font.width(time), PAD, low ? LOW : TEXT, true);
        });
    }

    private static Painter bar(Font font, MatchUi.Widget w) {
        String right = w.lines().isEmpty() ? "" : w.lines().get(0);
        boolean texts = !w.title().isEmpty() || !right.isEmpty();
        int inner = Math.max(BAR_WIDTH, font.width(w.title()) + font.width(right) + (right.isEmpty() ? 0 : 8));
        int width = inner + PAD * 2 + 3;
        int height = PAD * 2 + (texts ? 10 : 0) + 5;
        float fraction = fraction(w);
        int color = 0xFF000000 | w.color();
        return new Painter(width, height, (g, bw, bh) -> {
            panel(g, w, bw, bh);
            int x = PAD + 3, y = PAD;
            if (texts) {
                if (!w.title().isEmpty()) g.drawString(font, w.title(), x, y, TEXT, true);
                if (!right.isEmpty()) g.drawString(font, right, bw - PAD - font.width(right), y, DIM, true);
                y += 10;
            }
            g.fill(x, y, x + inner, y + 5, 0xC0000000);
            int filled = Math.round(inner * fraction);
            if (filled > 0) {
                g.fill(x, y, x + filled, y + 1, Argb.brighten(color, 0.45F));
                g.fill(x, y + 1, x + filled, y + 4, color);
                g.fill(x, y + 4, x + filled, y + 5, Argb.darken(color, 0.45F));
            }
        });
    }

    private static int tint(int color) {
        return Argb.withAlpha(Argb.darken(0xFF000000 | color, 0.35F), 0xB8);
    }

    private static Painter score(Font font, MatchUi.Widget w) {
        List<MatchUi.Entry> entries = w.entries();
        if (entries.isEmpty()) return null;
        boolean titled = !w.title().isEmpty();
        int top = titled ? 10 : 0;
        if (entries.size() == 2) {
            // two sides face to face: [name score] [score name]
            MatchUi.Entry a = entries.get(0), b = entries.get(1);
            int aw = font.width(a.label()) + font.width(a.value()) + (a.label().isEmpty() ? 0 : 6) + PAD * 2;
            int bw2 = font.width(b.label()) + font.width(b.value()) + (b.label().isEmpty() ? 0 : 6) + PAD * 2;
            int side = Math.max(aw, bw2);
            int width = Math.max(side * 2 + 2, titled ? font.width(w.title()) : 0);
            return new Painter(width, top + 9 + PAD * 2, (g, bw, bh) -> {
                if (titled) g.drawCenteredString(font, w.title(), bw / 2, 0, TEXT);
                int left = bw / 2 - 1 - side, right = bw / 2 + 1;
                g.fill(left, top, left + side, bh, tint(a.color()));
                g.fill(right, top, right + side, bh, tint(b.color()));
                g.drawString(font, a.label(), left + PAD, top + PAD, DIM, true);
                g.drawString(font, a.value(), left + side - PAD - font.width(a.value()), top + PAD, TEXT, true);
                g.drawString(font, b.value(), right + PAD, top + PAD, TEXT, true);
                g.drawString(font, b.label(), right + side - PAD - font.width(b.label()), top + PAD, DIM, true);
            });
        }
        int widest = titled ? font.width(w.title()) : 0;
        for (MatchUi.Entry e : entries) widest = Math.max(widest, font.width(e.label()) + font.width(e.value()) + 10);
        int width = widest + PAD * 2 + 3;
        int height = top + entries.size() * 10 + PAD * 2 - 1;
        return new Painter(width, height, (g, bw, bh) -> {
            if ((w.flags() & MatchUi.FLAG_NO_PANEL) == 0) g.fill(0, 0, bw, bh, PANEL);
            int y = PAD;
            if (titled) {
                g.drawString(font, w.title(), PAD + 3, y, TEXT, true);
                y += 10;
            }
            for (MatchUi.Entry e : entries) {
                g.fill(0, y - 1, 2, y + 9, 0xFF000000 | e.color());
                g.drawString(font, e.label(), PAD + 3, y, DIM, true);
                g.drawString(font, e.value(), bw - PAD - font.width(e.value()), y, TEXT, true);
                y += 10;
            }
        });
    }

    /** One icon of a row as it is drawn now. */
    private record Icon(ItemStack stack, String label, String badge, int count, float coolLeft, int coolTotal) {}

    private static Painter icons(Font font, MatchUi.Widget w, float partial) {
        List<Icon> icons = new ArrayList<>();
        MatchUiClient.Shown shown = MatchUiClient.WIDGETS.get(w.id());
        float passed = shown == null ? 0.0F : MatchUiClient.clock() - shown.since() + partial;
        for (MatchUi.Entry e : w.entries()) {
            icons.add(new Icon(MatchUiClient.icon(e.icon()), e.label(), e.value(), e.count(),
                    Math.max(0.0F, e.cooldownTicks() - passed), Math.max(e.cooldownTotal(), e.cooldownTicks())));
        }
        if (icons.isEmpty()) return null;
        boolean labels = (w.flags() & MatchUi.FLAG_LABELS) != 0;
        int width = icons.size() * SLOT + (icons.size() - 1) * 2;
        int height = SLOT + (labels ? 6 : 0);
        return new Painter(width, height, (g, bw, bh) -> {
            int x = 0;
            for (Icon icon : icons) {
                g.fill(x, 0, x + SLOT, SLOT, PANEL);
                g.fill(x, SLOT - 1, x + SLOT, SLOT, 0xFF000000 | w.color());
                if (!icon.stack().isEmpty()) {
                    g.renderItem(icon.stack(), x + 1, 1);
                } else if (!icon.label().isEmpty()) {
                    g.drawCenteredString(font, icon.label().substring(0, 1), x + SLOT / 2, 5, TEXT);
                }
                boolean cooling = icon.coolLeft() > 0.0F && icon.coolTotal() > 0;
                if (cooling) {
                    // the game's own cooldown cover: it shrinks from the top as the wait runs out
                    float f = Mth.clamp(icon.coolLeft() / icon.coolTotal(), 0.0F, 1.0F);
                    int from = 1 + Mth.floor(16.0F * (1.0F - f));
                    g.fill(RenderType.guiOverlay(), x + 1, from, x + 17, 17, 0x90FFFFFF);
                }
                g.pose().pushPose();
                g.pose().translate(0.0F, 0.0F, 200.0F);   // over the item, as the game's own counts are
                if (cooling && icon.coolLeft() >= 20.0F) {
                    g.drawCenteredString(font, String.valueOf(Mth.ceil(icon.coolLeft() / 20.0F)), x + SLOT / 2, 5, TEXT);
                } else if (icon.count() > 1) {
                    String count = String.valueOf(icon.count());
                    g.drawString(font, count, x + SLOT - 1 - font.width(count), SLOT - 9, TEXT, true);
                }
                if (!icon.badge().isEmpty()) small(g, font, icon.badge(), x + 1.5F, 1.5F, 0xFFFFE080, false);
                g.pose().popPose();
                if (labels && !icon.label().isEmpty()) small(g, font, icon.label(), x + SLOT / 2.0F, SLOT + 1.0F, DIM, true);
                x += SLOT + 2;
            }
        });
    }

    /** A text at half size; {@code centred} around x, else from x. */
    private static void small(GuiGraphics g, Font font, String text, float x, float y, int color, boolean centred) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        g.pose().scale(0.5F, 0.5F, 1.0F);
        g.drawString(font, text, centred ? -font.width(text) / 2 : 0, 0, color, true);
        g.pose().popPose();
    }

    private static Painter feed(Font font, MatchUi.Widget w, float partial) {
        ArrayDeque<MatchUiClient.Line> lines = MatchUiClient.FEEDS.get(w.id());
        if (lines == null || lines.isEmpty()) return null;
        int stay = MatchUiClient.feedTicks(w);
        int widest = 0;
        for (MatchUiClient.Line line : lines) widest = Math.max(widest, font.width(line.text()));
        int width = widest + PAD * 2;
        int height = lines.size() * 12 - 1;
        boolean right = rightSide(w.anchor()), left = leftSide(w.anchor());
        int clock = MatchUiClient.clock();
        return new Painter(width, height, (g, bw, bh) -> {
            int y = 0;
            for (MatchUiClient.Line line : lines) {
                float age = clock - line.at() + partial;
                float alpha = age <= stay ? 1.0F : 1.0F - (age - stay) / MatchUiClient.FADE;
                int color = Argb.fade(TEXT, alpha);
                if (alpha > 0.0F && Argb.fontVisible(color)) {
                    int lw = font.width(line.text()) + PAD * 2;
                    int x = right ? bw - lw : left ? 0 : (bw - lw) / 2;
                    if ((w.flags() & MatchUi.FLAG_NO_PANEL) == 0) g.fill(x, y, x + lw, y + 11, Argb.fade(PANEL, alpha));
                    g.drawString(font, line.text(), x + PAD, y + 1, color, true);
                }
                y += 12;
            }
        });
    }

    // ------------------------------------------------------- banner and hint

    private static float easeOut(float t) {
        float u = 1.0F - Mth.clamp(t, 0.0F, 1.0F);
        return 1.0F - u * u * u;
    }

    private static void banner(GuiGraphics g, Font font, Layout layout, MatchUiClient.BannerState banner, MatchUi.Widget place, float partial) {
        float age = MatchUiClient.clock() - banner.since() + partial;
        float in = easeOut(age / 8.0F);
        float out = age <= banner.ticks() ? 1.0F : 1.0F - (age - banner.ticks()) / MatchUiClient.FADE;
        float alpha = Math.min(in, out);
        int textColor = Argb.fade(TEXT, alpha), subColor = Argb.fade(DIM, alpha);
        if (alpha <= 0.0F || !Argb.fontVisible(textColor)) return;
        boolean sub = !banner.subtitle().isEmpty();
        int titleWidth = font.width(banner.text()) * 2, subWidth = sub ? font.width(banner.subtitle()) : 0;
        int width = Math.max(titleWidth, subWidth) + 24;
        int height = 6 + 18 + (sub ? 11 : 0) + 4;
        MatchUi.Anchor anchor = place == null ? MatchUi.Anchor.TOP : place.anchor();
        int dx = place == null ? 0 : place.dx();
        // without a place of its own a banner sits a little under the top row, clear of the boss bars
        int dy = place == null ? 14 : place.dy();
        float scale = place == null ? 1.0F : place.scale();
        int slide = Math.round((1.0F - in) * (layout.upward(anchor) ? 16 : -16));
        int stripe = Argb.fade(0xFF000000 | banner.color(), alpha);
        draw(g, layout, null, anchor, dx, dy + slide, scale, new Painter(width, height, (gg, bw, bh) -> {
            gg.fill(0, 0, bw, bh, Argb.fade(0xA0000000, alpha));
            gg.fill(0, 0, bw, 1, stripe);
            gg.fill(0, bh - 1, bw, bh, stripe);
            gg.pose().pushPose();
            gg.pose().translate(bw / 2.0F, 6.0F, 0.0F);
            gg.pose().scale(2.0F, 2.0F, 1.0F);
            gg.drawString(font, banner.text(), -font.width(banner.text()) / 2, 0, textColor, true);
            gg.pose().popPose();
            if (sub && Argb.fontVisible(subColor)) gg.drawString(font, banner.subtitle(), (bw - subWidth) / 2, 6 + 18, subColor, true);
        }));
    }

    private static void hint(GuiGraphics g, Font font, MatchUiClient.HintState hint, float partial, int width, int height) {
        float age = MatchUiClient.clock() - hint.since() + partial;
        float in = Mth.clamp(age / 4.0F, 0.0F, 1.0F);
        float out = age <= hint.ticks() ? 1.0F : 1.0F - (age - hint.ticks()) / MatchUiClient.FADE;
        int color = Argb.fade(TEXT, Math.min(in, out));
        if (!Argb.fontVisible(color) || Math.min(in, out) <= 0.0F) return;
        g.drawString(font, hint.text(), (width - font.width(hint.text())) / 2, height / 2 + 12, color, true);
    }
}
