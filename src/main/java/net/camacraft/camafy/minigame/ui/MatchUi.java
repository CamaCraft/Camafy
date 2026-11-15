package net.camacraft.camafy.minigame.ui;

import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;

/**
 * A match's interface on a client that has Camafy: HUD widgets, waypoints, a banner, a line under the crosshair. A
 * minigame host (Game Start) calls the methods here and never builds a packet; a player whose client lacks the
 * channel is left alone by every one of them ({@link #has} says which players have it, so the host can give the others
 * what a plain client can show).
 *
 * <p>The server decides everything and the client only draws: since 0.1.95 nothing comes back from a client. A match's
 * abilities are the pack's own (WallJump Unbound's double jump, Combat Roll, the swap-hands key, items), switched and
 * tuned through {@link net.camacraft.camafy.minigame.MatchPolicies}, so Camafy adds no key mapping of its own.
 *
 * <p>Texts are plain strings with section-sign colour codes. Colours are ARGB. An icon is an item id, or empty.
 *
 * @since 0.1.94
 */
public final class MatchUi {
    static final int MAX_TEXT = 256;
    static final int MAX_ID = 64;
    static final int MAX_LINES = 16;
    static final int MAX_ENTRIES = 16;

    /** An icon row writes each entry's label under its icon. */
    public static final int FLAG_LABELS = 2;
    /** A widget without the dark panel behind it. */
    public static final int FLAG_NO_PANEL = 4;

    private MatchUi() {}

    public enum Kind { OBJECTIVE, TIMER, BAR, SCORE, ICON_ROW, KILL_FEED, BANNER }

    /**
     * Where a widget sits. Widgets that share an anchor stack away from it in the order they were sent.
     * {@code HOTBAR_LEFT} and {@code HOTBAR_RIGHT} are beside the hotbar; {@code XP_BAR} puts a {@link Kind#BAR}
     * into the experience bar's slot through {@code client.gui.hud.XpBarSlot} (any other kind sits above the hotbar).
     */
    public enum Anchor { TOP_LEFT, TOP, TOP_RIGHT, LEFT, CENTER, RIGHT, BOTTOM_LEFT, BOTTOM, BOTTOM_RIGHT, HOTBAR_LEFT, HOTBAR_RIGHT, XP_BAR }

    /**
     * A row of a score, or an icon of an icon row.
     *
     * @param label         a team's or an icon's name
     * @param value         a score as text; for an icon, a short text over it (a key's name)
     * @param color         ARGB
     * @param icon          an item id for an icon row, else empty
     * @param count         drawn on the icon when above 1
     * @param cooldownTicks ticks until the icon is ready again, counted down by the client from when it arrived
     * @param cooldownTotal the whole cooldown, for how much of the icon is covered
     */
    public record Entry(String label, String value, int color, String icon, int count, int cooldownTicks, int cooldownTotal) {}

    /**
     * One widget as the client draws it; a widget sent again under the same id replaces the last.
     *
     * @param dx      an offset from the anchor in GUI pixels, to the right
     * @param dy      and downward
     * @param scale   1 for the game's own text size
     * @param title   an objective's title, a timer's or a bar's label
     * @param lines   an objective's lines; a bar's first line is written at its right end
     * @param value   a timer's seconds, a bar's amount, how long a kill feed's line stays (seconds)
     * @param max     a bar's full amount, the seconds below which a timer turns red, how many lines a kill feed keeps
     * @param rate    a timer's change per second (-1 counts down, 1 up, 0 stands still): the client counts on its own
     * @param color   ARGB: the panel's stripe, a bar's fill
     * @param flags   {@link #FLAG_LABELS}, {@link #FLAG_NO_PANEL}
     * @param entries a score's rows, an icon row's icons
     */
    public record Widget(String id, Kind kind, Anchor anchor, int dx, int dy, float scale, String title, List<String> lines,
                         float value, float max, float rate, int color, int flags, List<Entry> entries) {}

    /**
     * A marker in the world. With Xaero's Minimap on the client it is one of Xaero's waypoints, coloured and named,
     * on the minimap, in the world and on Xaero's World Map, never saved into the player's own waypoint sets
     * ({@code client.compat.xaero.XaeroWaypoints}); without it Camafy draws it over everything, held at the screen's
     * edge when it is out of view.
     *
     * @param dimension the world it is in; it is drawn only there
     * @param entityId  the network id of an entity to follow, or -1; the position is where it was when this was sent
     * @param icon      an item id, or empty for a plain mark
     * @param distance  whether the distance is written under it
     * @param ticks     how long it stays, 0 for until it is removed
     */
    public record Waypoint(String id, String dimension, double x, double y, double z, int entityId, String label, int color,
                           String icon, boolean distance, int ticks) {}

    /** Whether the player's client has the channel (a Camafy of 0.1.95 or newer). False for a fake player. */
    public static boolean has(@Nullable ServerPlayer player) {
        return player != null && MatchUiNet.NET.hasChannel(player);
    }

    // -------------------------------------------------------------- to a client

    /**
     * How the client treats what the match sends it: whether it drops everything of the match when it finds itself in
     * another world. Replaces what was sent before.
     */
    public static boolean setup(ServerPlayer player, boolean clearOnWorldChange) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Setup(clearOnWorldChange));
        return true;
    }

    public static boolean widget(ServerPlayer player, Widget widget) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.WidgetMessage(widget));
        return true;
    }

    public static boolean removeWidget(ServerPlayer player, String id) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Remove(MatchUiNet.Remove.WIDGET, id));
        return true;
    }

    /** A big line with a smaller one under it that slides in, stays for {@code ticks} and fades. */
    public static boolean banner(ServerPlayer player, String text, String subtitle, int ticks, int color) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Banner(text, subtitle, clampTicks(ticks), color));
        return true;
    }

    /** A line for a {@link Kind#KILL_FEED} widget ({@code widgetId} empty: every feed the client has). */
    public static boolean feed(ServerPlayer player, String widgetId, String line) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Feed(widgetId, line));
        return true;
    }

    /** A line under the crosshair for {@code ticks}; an empty text takes it away. */
    public static boolean hint(ServerPlayer player, String text, int ticks) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Hint(text, clampTicks(ticks)));
        return true;
    }

    public static boolean waypoint(ServerPlayer player, Waypoint waypoint) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.WaypointMessage(waypoint));
        return true;
    }

    public static boolean removeWaypoint(ServerPlayer player, String id) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Remove(MatchUiNet.Remove.WAYPOINT, id));
        return true;
    }

    /** Everything of the match off the player's screen: the match is over for them. */
    public static boolean clear(ServerPlayer player) {
        if (!has(player)) return false;
        MatchUiNet.NET.toPlayer(player, new MatchUiNet.Clear());
        return true;
    }

    private static int clampTicks(int ticks) {
        return Math.max(0, Math.min(20 * 600, ticks));
    }

    // ------------------------------------------- what 0.1.94's hosts still call

    /** @deprecated 0.1.95 took the ability keys out; kept so a host built against 0.1.94 still loads. */
    @Deprecated
    public static final int ABILITY_SLOTS = 6;
    /** @deprecated 0.1.95: an icon row draws its own entries; the client ignores this bit. */
    @Deprecated
    public static final int FLAG_ABILITIES = 1;

    /** @deprecated 0.1.95: clients report nothing any more; a host of 0.1.94 may still implement it, and is never called. */
    @Deprecated
    public interface Host {
        default void keyPressed(ServerPlayer player, int slot) {}

        default void airJump(ServerPlayer player) {}

        default void keysBound(ServerPlayer player, int mask) {}
    }

    /** @deprecated 0.1.95: no ability slots any more. */
    @Deprecated
    public record Ability(int slot, String name, String icon, int cooldownTicks) {}

    /** @deprecated 0.1.95: nothing to host; does nothing. */
    @Deprecated
    public static void host(@Nullable Host newHost) {
    }

    /** @deprecated 0.1.95: the abilities and air jumps are left out; the world flag is sent as {@link #setup(ServerPlayer, boolean)}. */
    @Deprecated
    public static boolean setup(ServerPlayer player, List<Ability> abilities, int airJumps, boolean clearOnWorldChange) {
        return setup(player, clearOnWorldChange);
    }

    /** @deprecated 0.1.95: no ability slots; does nothing. */
    @Deprecated
    public static boolean cooldown(ServerPlayer player, int slot, int remainingTicks, int totalTicks) {
        return false;
    }

    /** @deprecated 0.1.95: clients report nothing; always 0. */
    @Deprecated
    public static long passed() {
        return 0;
    }

    /** @deprecated 0.1.95: clients report nothing; always 0. */
    @Deprecated
    public static long dropped() {
        return 0;
    }
}
