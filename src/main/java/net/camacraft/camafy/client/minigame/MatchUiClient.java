package net.camacraft.camafy.client.minigame;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.gui.hud.HudBar;
import net.camacraft.camafy.client.gui.hud.HudOverlays;
import net.camacraft.camafy.client.gui.hud.XpBarSlot;
import net.camacraft.camafy.minigame.ui.MatchUi;
import net.camacraft.camafy.minigame.ui.MatchUiNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The client half of {@code camafy:matchui} ({@link MatchUi}): what a minigame host has sent this client, kept only
 * while the match lasts. Nothing here decides anything or sends anything back: the widgets, banner and hint are drawn
 * as sent ({@link MatchHud}), and the waypoints go to Xaero's Minimap and World Map when the client has them, else
 * Camafy draws them ({@link MatchWaypoints}).
 *
 * <p>The state goes when the server says so ({@code Clear}), when the player logs out or in, and, if the server
 * asked for it, when the client finds itself in another world. Until a server sends something none of this draws or
 * keeps anything.
 *
 * <p>Client thread only.
 *
 * @since 0.1.94
 */
public final class MatchUiClient {
    record Shown(MatchUi.Widget widget, int since) {}
    record Mark(MatchUi.Waypoint waypoint, int until) {}
    record Line(String text, int at) {}
    record BannerState(String text, String subtitle, int since, int ticks, int color) {}
    record HintState(String text, int since, int ticks) {}

    /** How long a banner or a hint takes to fade once its time is up, and a feed line likewise (ticks). */
    static final int FADE = 12;

    private static boolean active;
    private static boolean clearOnWorldChange;
    static final Map<String, Shown> WIDGETS = new LinkedHashMap<>();
    static final Map<String, Mark> WAYPOINTS = new LinkedHashMap<>();
    static final Map<String, ArrayDeque<Line>> FEEDS = new HashMap<>();
    private static final Map<String, ItemStack> ICONS = new HashMap<>();
    @Nullable static BannerState banner;
    @Nullable static HintState hint;
    /** Client ticks counted while something of a match is held; the clock every timing here is on. */
    private static int clock;
    @Nullable private static ResourceKey<Level> world;

    private MatchUiClient() {}

    /** Called once from {@code CamafyClient.init}. */
    public static void init(IEventBus forge, IEventBus mod) {
        mod.addListener((RegisterGuiOverlaysEvent e) -> HudOverlays.above(e, VanillaGuiOverlay.ITEM_NAME, "match_hud",
                MatchHud::render, HudOverlays.Gate.DEBUG_SCREEN));
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tick();
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            clear();
            net.camacraft.camafy.minigame.MechanicGates.clientReset();
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> clear());
        forge.addListener((RenderLevelStageEvent e) -> MatchWaypoints.capture(e));
        forge.addListener((CustomizeGuiOverlayEvent.BossEventProgress e) -> MatchHud.bossBarDrawn(e.getGuiGraphics()));
        // a bar a match puts into the experience bar's place gives way to a charge or a fishing bar
        XpBarSlot.claim(Camafy.id("match_bar"), 50, new XpBarSlot.Claim() {
            @Override
            public boolean active() {
                return xpBar() != null;
            }

            @Override
            public void render(GuiGraphics graphics, int x, int y, float partialTick) {
                Shown shown = xpBar();
                if (shown == null) return;
                MatchUi.Widget w = shown.widget();
                HudBar.draw(graphics, x, y, MatchHud.fraction(w), 0xFF000000 | w.color(), HudBar.Style.XP_BEVEL);
                if (!w.lines().isEmpty()) MatchHud.outlined(graphics, w.lines().get(0), x + HudBar.WIDTH / 2, y - 6, 0xFF000000 | w.color());
            }
        });
    }

    // --------------------------------------------------------------- messages

    public static void onSetup(MatchUiNet.Setup setup) {
        worldCheck();
        active = true;
        clearOnWorldChange = setup.clearOnWorldChange();
    }

    public static void onWidget(MatchUi.Widget widget) {
        worldCheck();
        active = true;
        WIDGETS.put(widget.id(), new Shown(widget, clock));
    }

    public static void onRemove(int what, String id) {
        worldCheck();
        if (what == MatchUiNet.Remove.WIDGET) {
            WIDGETS.remove(id);
            FEEDS.remove(id);
        } else if (what == MatchUiNet.Remove.WAYPOINT) {
            if (WAYPOINTS.remove(id) != null) MatchWaypoints.removed(id);
        }
    }

    public static void onBanner(String text, String subtitle, int ticks, int color) {
        worldCheck();
        active = true;
        banner = text.isEmpty() && subtitle.isEmpty() ? null : new BannerState(text, subtitle, clock, Math.max(20, ticks), color);
    }

    public static void onFeed(String widget, String line) {
        worldCheck();
        if (line.isEmpty()) return;
        for (Shown shown : WIDGETS.values()) {
            MatchUi.Widget w = shown.widget();
            if (w.kind() != MatchUi.Kind.KILL_FEED || (!widget.isEmpty() && !widget.equals(w.id()))) continue;
            ArrayDeque<Line> lines = FEEDS.computeIfAbsent(w.id(), k -> new ArrayDeque<>());
            lines.addLast(new Line(line, clock));
            int keep = w.max() >= 1 ? Math.min(12, (int) w.max()) : 5;
            while (lines.size() > keep) lines.removeFirst();
        }
    }

    public static void onHint(String text, int ticks) {
        worldCheck();
        active = true;
        hint = text.isEmpty() ? null : new HintState(text, clock, Math.max(10, ticks));
    }

    public static void onWaypoint(MatchUi.Waypoint waypoint) {
        worldCheck();
        active = true;
        WAYPOINTS.put(waypoint.id(), new Mark(waypoint, waypoint.ticks() > 0 ? clock + waypoint.ticks() : Integer.MAX_VALUE));
        MatchWaypoints.changed(waypoint);
    }

    public static void onClear() {
        clear();
    }

    // ------------------------------------------------------------------ state

    /** Everything of a match gone: nothing is drawn, no waypoint is left on Xaero's maps. */
    public static void clear() {
        active = false;
        clearOnWorldChange = false;
        WIDGETS.clear();
        WAYPOINTS.clear();
        MatchWaypoints.clearAll();
        FEEDS.clear();
        ICONS.clear();
        banner = null;
        hint = null;
        MatchHud.forget();
    }

    /**
     * Notices a change of world before anything else is done with the state: what a server sends after it has moved
     * the player is for the new world and must not be dropped with the old.
     */
    private static void worldCheck() {
        Minecraft mc = Minecraft.getInstance();
        ResourceKey<Level> now = mc.level == null ? null : mc.level.dimension();
        if (Objects.equals(now, world)) return;
        boolean had = world != null;
        world = now;
        if (active && clearOnWorldChange && had) clear();
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        worldCheck();
        if (!active || mc.player == null) return;
        if (!mc.isPaused()) clock++;
        if (banner != null && clock - banner.since() >= banner.ticks() + FADE) banner = null;
        if (hint != null && clock - hint.since() >= hint.ticks() + FADE) hint = null;
        if (!WAYPOINTS.isEmpty()) {
            for (Iterator<Mark> it = WAYPOINTS.values().iterator(); it.hasNext(); ) {
                Mark m = it.next();
                if (clock < m.until()) continue;
                it.remove();
                MatchWaypoints.removed(m.waypoint().id());
            }
            MatchWaypoints.tick(mc, clock);
        }
        if (!FEEDS.isEmpty()) {
            for (Iterator<Map.Entry<String, ArrayDeque<Line>>> it = FEEDS.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, ArrayDeque<Line>> e = it.next();
                Shown shown = WIDGETS.get(e.getKey());
                int stay = shown == null ? 0 : feedTicks(shown.widget());
                e.getValue().removeIf(line -> clock - line.at() >= stay + FADE);
                if (shown == null) it.remove();
            }
        }
    }

    static int feedTicks(MatchUi.Widget feed) {
        return feed.value() > 0 ? Math.round(Mth.clamp(feed.value(), 1.0F, 60.0F) * 20.0F) : 120;
    }

    /** Whether anything of a match is held. */
    public static boolean active() {
        return active;
    }

    static int clock() {
        return clock;
    }

    @Nullable
    static Shown xpBar() {
        if (!active || WIDGETS.isEmpty()) return null;
        for (Shown shown : WIDGETS.values()) {
            if (shown.widget().kind() == MatchUi.Kind.BAR && shown.widget().anchor() == MatchUi.Anchor.XP_BAR) return shown;
        }
        return null;
    }

    static boolean hasWaypoints() {
        return active && !WAYPOINTS.isEmpty();
    }

    /** The item an icon id names, as a stack to draw; empty for no id or an unknown one. */
    static ItemStack icon(String id) {
        if (id == null || id.isEmpty()) return ItemStack.EMPTY;
        return ICONS.computeIfAbsent(id, key -> {
            ResourceLocation name = ResourceLocation.tryParse(key);
            if (name == null || !ForgeRegistries.ITEMS.containsKey(name)) return ItemStack.EMPTY;
            return new ItemStack(Objects.requireNonNull(ForgeRegistries.ITEMS.getValue(name)));
        });
    }

    /** A timer's seconds as they stand now: the server's value, counted on by the client since it arrived. */
    static float timerSeconds(Shown shown, float partial) {
        MatchUi.Widget w = shown.widget();
        return Math.max(0.0F, w.value() + w.rate() * (clock - shown.since() + partial) / 20.0F);
    }

    /**
     * What is held, as text, for tests and for a look from outside: {@code active}, {@code widget.<id>}
     * (kind|anchor) with {@code .title}, {@code .lines}, {@code .value}, {@code .max}, {@code .entries}
     * (label=value;...), {@code feed.<id>}, {@code waypoint.<id>} (label|x y z|entity id), {@code banner},
     * {@code banner.subtitle}, {@code hint}, {@code waypoints.by} (xaero when Xaero's Minimap shows the waypoints,
     * camafy when Camafy draws them, none without any) and {@code waypoint.<id>.xaero} (the waypoint's place on Xaero's
     * list, x y z, when it is there); and from the last frame drawn
     * {@code widget.<id>.rect} (where the widget was drawn: x y width height in GUI pixels) and {@code sidebar.rect}
     * (the sidebar scoreboard's rectangle the widgets were laid out around; empty for none).
     */
    public static Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("active", String.valueOf(active));
        out.put("clearOnWorldChange", String.valueOf(clearOnWorldChange));
        for (Shown shown : WIDGETS.values()) {
            MatchUi.Widget w = shown.widget();
            String key = "widget." + w.id();
            out.put(key, w.kind() + "|" + w.anchor());
            out.put(key + ".title", w.title());
            out.put(key + ".lines", String.join("\n", w.lines()));
            out.put(key + ".value", String.valueOf(w.kind() == MatchUi.Kind.TIMER ? timerSeconds(shown, 0.0F) : w.value()));
            out.put(key + ".max", String.valueOf(w.max()));
            StringBuilder entries = new StringBuilder();
            for (MatchUi.Entry e : w.entries()) {
                if (entries.length() > 0) entries.append(';');
                entries.append(e.label()).append('=').append(e.value());
            }
            out.put(key + ".entries", entries.toString());
        }
        for (Map.Entry<String, ArrayDeque<Line>> e : FEEDS.entrySet()) {
            StringBuilder lines = new StringBuilder();
            for (Line line : e.getValue()) {
                if (lines.length() > 0) lines.append('\n');
                lines.append(line.text());
            }
            out.put("feed." + e.getKey(), lines.toString());
        }
        for (Mark mark : WAYPOINTS.values()) {
            MatchUi.Waypoint w = mark.waypoint();
            out.put("waypoint." + w.id(), w.label() + "|" + w.x() + " " + w.y() + " " + w.z() + "|" + w.entityId());
            String onXaero = MatchWaypoints.onXaero(w.id());
            if (onXaero != null) out.put("waypoint." + w.id() + ".xaero", onXaero);
        }
        out.put("waypoints.by", WAYPOINTS.isEmpty() ? "none" : MatchWaypoints.byXaero() ? "xaero" : "camafy");
        if (banner != null) {
            out.put("banner", banner.text());
            out.put("banner.subtitle", banner.subtitle());
        }
        if (hint != null) out.put("hint", hint.text());
        for (Map.Entry<String, String> e : MatchHud.rects().entrySet()) out.put("widget." + e.getKey() + ".rect", e.getValue());
        out.put("sidebar.rect", MatchHud.sidebarRect());
        return out;
    }
}
