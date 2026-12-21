package net.camacraft.camafy.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.gui.theme.DashboardTheme;
import net.camacraft.camafy.client.gui.theme.ThemedButton;
import net.camacraft.camafy.screen.ScreenDef;
import net.camacraft.camafy.screen.ScreenNet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * A screen the server sent, drawn in the dashboard look: a centred panel with a header band (title, subtitle, the
 * accent stripe, a close button when Escape may close it and the footer has no Close of its own), the body (scrolls
 * when it is taller than the window allows) and the footer row. Every layout is in GUI pixels, so it follows the GUI
 * scale; the panel never leaves the window. The game does not pause.
 *
 * <p>The view keeps what the player has typed, ticked and slid per screen of the session, the scroll of the body and
 * of each list, the chosen tab of each tabs element and the focused control, across updates, a resize and a screen
 * of the same id opened again over it.
 */
public final class ServerScreenView extends Screen {
    private static final int PAD = 8;
    private static final int GAP = 4;

    int session, version;
    ScreenDef def;
    ScreenDef.Screen screen;
    boolean ended;
    /** Covered by a screen of the client's own (a link's confirmation): its removal is no close. */
    private boolean suspended;
    /** The server closed it, or another screen of the server took its place: no close to report. */
    private boolean silent;

    final Map<String, Map<String, Object>> values = new HashMap<>();
    /**
     * Texts read once per field value (0.1.139): by the JSON value's identity, which an update replaces, so a changed
     * text is read again; emptied with every layout from scratch.
     */
    private final Map<JsonElement, Component> textCache = new java.util.IdentityHashMap<>();
    /** Text fields read from JSON since the game started (for tests: drawing a frame reads none). */
    static long textsRead;
    /** The header's lines, split once per title and width (0.1.139). */
    @Nullable
    private Component titleFor, subtitleFor;
    private int titleWidth = -1;
    private List<FormattedCharSequence> titleLines = List.of(), subtitleLines = List.of();
    /** A tooltip's lines, split once per tooltip (0.1.139). */
    @Nullable
    private Component tooltipFor;
    private List<FormattedCharSequence> tooltipLines = List.of();
    private final Map<String, Double> scroll = new HashMap<>();
    private final Map<String, String> tabChoice = new HashMap<>();
    private final Map<String, AbstractWidget> widgets = new LinkedHashMap<>();
    private final Map<AbstractWidget, Rect> clipOf = new HashMap<>();
    private final Map<AbstractWidget, String> elementOf = new HashMap<>();
    private final List<Node> nodes = new ArrayList<>();
    private final List<Region> regions = new ArrayList<>();
    private final Map<String, Long> typed = new HashMap<>();
    @Nullable
    private String focusKey;
    @Nullable
    private Region dragging;

    int left, top, panelW, panelH;
    private int headerH, bodyTop, bodyBottom, footerTop, footerH;
    /** The header's × is shown (0.1.133: only where Escape closes the screen and its footer has no Close of its own). */
    private boolean headerClose;
    /** The footer's own Close, the one close control the screen shows, or null. */
    @Nullable
    private String footerCloseId;

    /** The way back (0.1.132): whether the server answers Back, the title of the screen this one was opened from. */
    private boolean backOk;
    @Nullable
    private Component backTo;
    /** The carried screens behind the one on display, the latest last (the server keeps the same). */
    private final Deque<String> trail = new ArrayDeque<>();
    /** Back to the screen this one was opened from was asked for: the server's answer is awaited (since when). */
    private long backAsked;
    /** How the screens this client left for others looked (scroll, tabs), by id, for when Back brings one again. */
    private static final Map<String, Look> LOOKS = new LinkedHashMap<>();
    private static final int LOOKS_KEPT = 8;

    private record Look(Map<String, Double> scroll, Map<String, String> tabs) {}

    record Rect(int x, int y, int w, int h) {
        boolean contains(double px, double py) {
            return px >= x && py >= y && px < x + w && py < y + h;
        }

        Rect intersect(Rect o) {
            int x1 = Math.max(x, o.x), y1 = Math.max(y, o.y), x2 = Math.min(x + w, o.x + o.w), y2 = Math.min(y + h, o.y + o.h);
            return new Rect(x1, y1, Math.max(0, x2 - x1), Math.max(0, y2 - y1));
        }

        boolean overlaps(int ox, int oy, int ow, int oh) {
            return ox < x + w && ox + ow > x && oy < y + h && oy + oh > y;
        }
    }

    /** Something drawn by the screen itself (not a widget). */
    private record Node(ScreenDef.Element el, String kind, int x, int y, int w, int h, Rect clip, Object data) {}

    /** A scrolled area: the body ({@code ""}) or a list; {@code seen} is the part of it inside what holds it. */
    private record Region(String id, Rect view, Rect seen, int content) {
        int max() {
            return Math.max(0, content - view.h);
        }
    }

    ServerScreenView(int session, int version, ScreenDef def, @Nullable JsonObject back) {
        super(Component.empty());
        this.session = session;
        this.version = version;
        this.def = def;
        this.screen = def.root();
        resetValues();
        readBack(back, true);
    }

    /** What the server said of the way back; {@code place} also takes the carried screen it shows and the way there. */
    private void readBack(@Nullable JsonObject back, boolean place) {
        backOk = back != null && bool(back, "ok", false);
        backTo = back != null && back.has("to") ? text(back, "to") : null;
        backAsked = 0;
        if (!place) return;
        trail.clear();
        if (back == null) return;
        if (back.get("trail") instanceof JsonArray t) {
            for (JsonElement e : t) if (e.isJsonPrimitive() && def.screen(e.getAsString()) != null) trail.addLast(e.getAsString());
        }
        ScreenDef.Screen at = back.has("at") ? def.screen(str(back, "at", "")) : null;
        if (at != null) screen = at;
        if (bool(back, "return", false)) {
            Look look = LOOKS.remove(def.id());
            if (look != null) {
                scroll.putAll(look.scroll);
                tabChoice.putAll(look.tabs);
            }
        }
    }

    /** Keeps how this screen looks, for a Back that brings it again. */
    private void rememberLook() {
        LOOKS.remove(def.id());
        LOOKS.put(def.id(), new Look(new HashMap<>(scroll), new HashMap<>(tabChoice)));
        while (LOOKS.size() > LOOKS_KEPT) LOOKS.remove(LOOKS.keySet().iterator().next());
    }

    /** Called when the player leaves the server. */
    static void forgetLooks() {
        LOOKS.clear();
    }

    // ------------------------------------------------------------------ the session

    private void resetValues() {
        values.clear();
        for (ScreenDef.Screen s : def.screens()) {
            Map<String, Object> v = new LinkedHashMap<>();
            for (ScreenDef.Element e : s.inputs()) v.put(e.id, initial(e));
            values.put(s.id, v);
        }
    }

    private static Object initial(ScreenDef.Element e) {
        JsonObject o = e.json();
        return switch (e.type) {
            case "toggle" -> o.has("value") && o.get("value").getAsBoolean();
            case "slider" -> o.has("value") ? o.get("value").getAsDouble() : e.min();
            default -> o.has("value") && o.get("value").isJsonPrimitive() ? o.get("value").getAsString() : "";
        };
    }

    /** Another session's screen in this one's place: what the player set is kept where the screen is the same one. */
    void replace(int session, int version, ScreenDef next, @Nullable JsonObject back) {
        boolean same = next.id().equals(def.id());
        if (!same) rememberLook();
        Map<String, Map<String, Object>> old = new HashMap<>(values);
        String current = screen.id;
        this.session = session;
        this.version = version;
        this.def = next;
        resetValues();
        if (same) {
            // a host that redraws its screen: the player's own typing stays
            for (Map.Entry<String, Map<String, Object>> e : old.entrySet()) {
                Map<String, Object> mine = values.get(e.getKey());
                if (mine == null) continue;
                for (Map.Entry<String, Object> v : e.getValue().entrySet()) {
                    ScreenDef.Screen s = next.screen(e.getKey());
                    ScreenDef.Element el = s == null ? null : s.element(v.getKey());
                    if (el != null && el.type.equals("input") && mine.containsKey(v.getKey())) mine.put(v.getKey(), v.getValue());
                }
            }
            ScreenDef.Screen keep = next.screen(current);
            screen = keep != null ? keep : next.root();
            // the way through carried screens stays the player's (what they did since the server drew it counts)
            trail.removeIf(id -> next.screen(id) == null);
            if (keep == null) trail.clear();
            readBack(back, false);
        } else {
            screen = next.root();
            scroll.clear();
            tabChoice.clear();
            focusKey = null;
            readBack(back, true);
        }
        dropWidgets();
        if (minecraft != null) relayout(true);
    }

    void applyUpdate(int newVersion, JsonArray changes) {
        version = newVersion;
        for (JsonElement ce : changes) {
            if (!ce.isJsonObject()) continue;
            JsonObject c = ce.getAsJsonObject();
            String sid = c.has("screen") ? c.get("screen").getAsString() : screen.id;
            ScreenDef.Screen s = def.screen(sid);
            if (s == null) continue;
            String id = c.has("id") ? c.get("id").getAsString() : "";
            if (id.isEmpty()) {
                for (String key : new String[] {"title", "subtitle"}) if (c.has(key)) s.json().add(key, c.get(key));
                continue;
            }
            ScreenDef.Element el = s.element(id);
            if (el == null) continue;
            for (Map.Entry<String, JsonElement> f : c.entrySet()) {
                if (!f.getKey().equals("id") && !f.getKey().equals("screen")) el.json().add(f.getKey(), f.getValue());
            }
            Map<String, Object> mine = values.computeIfAbsent(sid, k -> new LinkedHashMap<>());
            if (el.isInput() && c.has("value")) {
                mine.put(id, initial(el));
            } else if (el.isInput()) {
                // the value the player set stays where the new limits allow it (the server does the same)
                Object kept = net.camacraft.camafy.screen.ServerScreens.check(el, mine.get(id));
                mine.put(id, kept != null ? kept : initial(el));
            }
            if (s == screen) dropWidgets(id);
        }
        if (minecraft != null) relayout(true);
    }

    /** The server ended the session. */
    void endByServer() {
        ended = true;
        silent = true;
        if (minecraft != null && minecraft.screen == this) minecraft.setScreen(null);
    }

    /** Another of the server's screens takes this one's place (the session ended without a close of the client's). */
    void quiet() {
        silent = true;
        ended = true;
    }

    @Override
    public void tick() {
        if (ended && minecraft != null && minecraft.screen == this) {
            minecraft.setScreen(null);
            return;
        }
        for (AbstractWidget w : widgets.values()) {
            if (w instanceof EditBox box) box.tick();
            else if (w instanceof MultiLineEditBox area) area.tick();
        }
        // a Back the server did not answer (it dropped the report) can be pressed again after a while
        if (backAsked != 0 && System.currentTimeMillis() - backAsked > 2000) {
            backAsked = 0;
            relayout(false);
        }
        // a text input tells the server of a change after a short pause in the typing (its own "pause" since 0.1.141)
        if (!typed.isEmpty()) {
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Long> e : new ArrayList<>(typed.entrySet())) {
                ScreenDef.Element el = screen.element(e.getKey());
                long pause = el == null ? 400 : Mth.clamp(num(el.json(), "pause", 400), 50, 2000);
                if (now - e.getValue() < pause) continue;
                typed.remove(e.getKey());
                if (el != null) changed(el);
            }
        }
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        dropWidgets();
        relayout(true);
    }

    private void dropWidgets() {
        for (AbstractWidget w : widgets.values()) removeWidget(w);
        widgets.clear();
        clipOf.clear();
        elementOf.clear();
    }

    private void dropWidgets(String id) {
        widgets.entrySet().removeIf(e -> {
            if (e.getKey().equals(id) || e.getKey().startsWith(id + "/")) {
                removeWidget(e.getValue());
                clipOf.remove(e.getValue());
                elementOf.remove(e.getValue());
                return true;
            }
            return false;
        });
    }

    private Component text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return Component.empty();
        Component cached = textCache.get(e);
        if (cached != null) return cached;
        Component c;
        textsRead++;
        try {
            c = Component.Serializer.fromJson(e);
            if (c == null) c = Component.empty();
        } catch (RuntimeException ex) {
            c = Component.literal(e.isJsonPrimitive() ? e.getAsString() : "");
        }
        if (textCache.size() > 2048) textCache.clear();
        textCache.put(e, c);
        return c;
    }

    /** A tooltip's lines, split again only when the tooltip is another (0.1.139). */
    private List<FormattedCharSequence> tooltipLines(Component tip) {
        if (tip != tooltipFor) {
            tooltipFor = tip;
            tooltipLines = font.split(tip, 220);
        }
        return tooltipLines;
    }

    private List<Component> lines(JsonObject o) {
        List<Component> out = new ArrayList<>();
        JsonElement e = o.get("lines");
        if (e != null && e.isJsonArray()) for (JsonElement l : e.getAsJsonArray()) {
            try {
                Component c = Component.Serializer.fromJson(l);
                if (c != null) out.add(c);
            } catch (RuntimeException ignored) {
                // checked by the server
            }
        }
        return out;
    }

    /** An item card's {@code line_rows} (0.1.152): the rows each line takes, or null for as many as it needs. */
    @Nullable
    private static int[] rows(JsonObject o) {
        JsonElement e = o.get("line_rows");
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().isEmpty()) return null;
        JsonArray a = e.getAsJsonArray();
        int[] out = new int[Math.min(a.size(), ScreenDef.MAX_LINES)];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).isJsonPrimitive() ? Mth.clamp(a.get(i).getAsInt(), 0, 4) : 1;
        return out;
    }

    private static int num(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
    }

    private static String str(JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : fallback;
    }

    private int accent() {
        JsonElement a = screen.json().get("accent");
        return a == null ? DashboardTheme.ACCENT : ScreenDef.colour(a, DashboardTheme.ACCENT);
    }

    /** Lays the screen out again; {@code full} also builds the widgets a change has dropped. */
    void relayout(boolean full) {
        if (minecraft == null) return;
        if (full) textCache.clear();
        nodes.clear();
        regions.clear();
        for (AbstractWidget w : widgets.values()) w.visible = false;
        JsonObject sj = screen.json();
        int wanted = num(sj, "width", 0);
        panelW = Mth.clamp(wanted > 0 ? wanted : 320, Math.min(160, width - 16), Math.max(160, width - 16));
        panelW = Math.min(panelW, width - 8);
        boolean subtitle = sj.has("subtitle") && !text(sj, "subtitle").getString().isEmpty();
        headerH = subtitle ? 34 : 24;
        int contentW = panelW - 2 * PAD;
        // the footer row, after the Back button where there is a way back (0.1.132)
        List<ScreenDef.Element> footer = visible(screen.footer());
        boolean back = canGoBack();
        int backW = back ? Math.min(contentW, buttonMin(backLabel(), false)) : 0;
        int footW = back ? Math.max(10, contentW - backW - GAP) : contentW;
        footerH = 0;
        if (!footer.isEmpty() || back) footerH = Math.max(back ? 20 : 0, row(footer, 0, 0, footW, null, false, "center", GAP)) + 10;
        // the body, measured to see whether it scrolls
        List<ScreenDef.Element> body = visible(screen.body());
        int contentH = column(body, 0, 0, contentW, null, false, GAP);
        int wantedH = num(sj, "height", 0);
        int natural = headerH + PAD + contentH + PAD + footerH;
        panelH = Math.min(height - 16, wantedH > 0 ? Math.max(80, wantedH) : natural);
        panelH = Math.max(Math.min(60, height - 4), panelH);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        bodyTop = top + headerH + PAD;
        bodyBottom = top + panelH - footerH - PAD + (footerH > 0 ? 2 : 0);
        footerTop = top + panelH - footerH;
        int viewH = Math.max(10, bodyBottom - bodyTop);
        boolean scrolls = contentH > viewH;
        int bodyW = scrolls ? contentW - 6 : contentW;
        if (scrolls) contentH = column(body, 0, 0, bodyW, null, false, GAP);
        Rect bodyView = new Rect(left + 1, bodyTop - 2, panelW - 2, viewH + 4);
        Region bodyRegion = new Region("", bodyView, bodyView, contentH + 4);
        regions.add(bodyRegion);
        double s = Mth.clamp(scroll.getOrDefault("", 0.0), 0, bodyRegion.max());
        scroll.put("", s);
        column(body, left + PAD, bodyTop - (int) s, bodyW, bodyView, true, GAP);
        Rect footView = new Rect(left + 1, footerTop, panelW - 2, footerH);
        if (!footer.isEmpty()) row(footer, left + PAD + (back ? backW + GAP : 0), footerTop + 5, footW, footView, true, "center", GAP);
        if (back) {
            ScreenWidgets.CardButton b = (ScreenWidgets.CardButton) widget("$back", () -> {
                ScreenWidgets.CardButton nb = new ScreenWidgets.CardButton(0, 0, 10, 10, backLabel(), press -> back());
                Component to = backTarget();
                if (to != null) nb.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatableWithFallback("camafy.screen.back_to", "Back to %s", to)));
                return nb;
            });
            place(b, null, left + PAD, footerTop + 5, backW, 20, footView);
            b.active = backAsked == 0;
        } else {
            AbstractWidget stale = widgets.remove("$back");
            if (stale != null) {
                removeWidget(stale);
                clipOf.remove(stale);
            }
        }
        // one close control (0.1.133): a footer with a Close of its own (a button that only closes) takes the header's ×
        // away; a screen without one keeps the ×, so every screen Escape closes can be closed by a click
        ScreenDef.Element ownClose = footerClose(footer);
        footerCloseId = ownClose == null ? null : ownClose.id;
        headerClose = bool(sj, "escape", true) && ownClose == null;
        if (headerClose) {
            ThemedButton x = (ThemedButton) widget("$close", () -> ThemedButton.of(Component.literal("×"), 0, 0, 16, 16, b -> onClose())
                    .tooltip(Component.translatableWithFallback("camafy.screen.close", "Close")));
            place(x, null, left + panelW - 20, top + 4, 16, 16, new Rect(left, top, panelW, headerH));
        } else {
            AbstractWidget stale = widgets.remove("$close");
            if (stale != null) {
                removeWidget(stale);
                clipOf.remove(stale);
            }
        }
        if (focusKey != null && getFocused() == null) {
            AbstractWidget f = widgets.get(focusKey);
            if (f != null && f.visible) super.setFocused(f);
        }
    }

    /**
     * The footer's own Close (0.1.133): the first usable button in the footer (in a row or other layout of it too) whose
     * actions close the screen and do nothing else (a sound may go with it): the same as the header's ×. Null when
     * there is none (a footer of buttons that send, open or run something keeps the ×).
     */
    @Nullable
    static ScreenDef.Element footerClose(List<ScreenDef.Element> footer) {
        for (ScreenDef.Element e : footer) {
            ScreenDef.Element found = closeIn(e);
            if (found != null) return found;
        }
        return null;
    }

    @Nullable
    private static ScreenDef.Element closeIn(ScreenDef.Element e) {
        if (!e.visible()) return null;
        if (e.type.equals("button")) return e.usable() && closesOnly(e.actions()) ? e : null;
        for (ScreenDef.Element c : e.children()) {
            ScreenDef.Element found = closeIn(c);
            if (found != null) return found;
        }
        return null;
    }

    /** Actions that close the screen and do nothing else but play a sound. */
    static boolean closesOnly(JsonArray actions) {
        boolean close = false;
        for (JsonElement a : actions) {
            if (!a.isJsonObject()) return false;
            String type = str(a.getAsJsonObject(), "type", "");
            if (type.equals("close")) close = true;
            else if (!type.equals("sound")) return false;
        }
        return close;
    }

    private List<ScreenDef.Element> visible(List<ScreenDef.Element> list) {
        List<ScreenDef.Element> out = new ArrayList<>();
        for (ScreenDef.Element e : list) if (e.visible()) out.add(e);
        return out;
    }

    private int column(List<ScreenDef.Element> list, int x, int y, int w, @Nullable Rect clip, boolean place, int gap) {
        int h = 0;
        boolean first = true;
        for (ScreenDef.Element e : list) {
            if (!e.visible()) continue;
            if (!first) h += gap;
            h += lay(e, x, y + h, w, clip, place);
            first = false;
        }
        return h;
    }

    /**
     * A row: each child at least as wide as its label needs ({@link #minWidth}); a child with a width of its own is
     * given it, or what its label needs where that is more; in a stretching row the others share the rest, each at
     * least what it needs. Children that do not fit side by side go on to another line (0.1.132; before, a row too
     * narrow cut every child alike and a label scrolled inside its button). Returns its height.
     */
    private int row(List<ScreenDef.Element> list, int x, int y, int w, @Nullable Rect clip, boolean place, String align, int gap) {
        List<ScreenDef.Element> kids = visible(list);
        if (kids.isEmpty()) return 0;
        boolean stretch = align.equals("stretch");
        int n = kids.size();
        int[] base = new int[n];
        boolean[] flex = new boolean[n];
        for (int i = 0; i < n; i++) {
            ScreenDef.Element k = kids.get(i);
            int min = Math.min(w, minWidth(k, w));
            int fw = num(k.json(), "width", 0);
            if (fw > 0 && !k.type.equals("image")) base[i] = Math.min(w, Math.max(fw, min));
            else if (fw > 0) base[i] = Math.min(w, fw);
            else if (stretch) {
                base[i] = min;
                flex[i] = true;
            } else base[i] = Math.min(w, Math.max(natural(k, w), min));
        }
        int h = 0, start = 0;
        while (start < n) {
            int end = start + 1, used = base[start];
            while (end < n && used + gap + base[end] <= w) used += gap + base[end++];
            if (start > 0) h += gap;
            h += line(kids, base, flex, start, end, x, y + h, w, clip, place, align, gap);
            start = end;
        }
        return h;
    }

    /** One line of a row: children {@code from} to {@code to}, each at least its {@code base} width. */
    private int line(List<ScreenDef.Element> kids, int[] base, boolean[] flex, int from, int to, int x, int y, int w, @Nullable Rect clip,
                     boolean place, String align, int gap) {
        int m = to - from;
        int[] widths = new int[m];
        int taken = gap * (m - 1), flexes = 0;
        for (int i = 0; i < m; i++) {
            widths[i] = base[from + i];
            taken += widths[i];
            if (flex[from + i]) flexes++;
        }
        int free = w - taken;
        if (flexes > 0) {
            // the stretching children share what is left: alike where they can, each at least what it needs
            int pool = free;
            for (int i = 0; i < m; i++) if (flex[from + i]) pool += widths[i];
            boolean[] settled = new boolean[m];
            int left = flexes;
            for (boolean again = true; again && left > 0; ) {
                again = false;
                int share = pool / left;
                for (int i = 0; i < m; i++) {
                    if (!flex[from + i] || settled[i] || widths[i] <= share) continue;
                    settled[i] = true;
                    pool -= widths[i];
                    left--;
                    again = true;
                }
            }
            int share = left > 0 ? Math.max(10, pool / left) : 0;
            for (int i = 0; i < m; i++) if (flex[from + i] && !settled[i]) widths[i] = share;
            free = 0;
        }
        int cx = x + switch (align) {
            case "center" -> Math.max(0, free) / 2;
            case "end" -> Math.max(0, free);
            default -> 0;
        };
        int h = 0;
        for (int i = 0; i < m; i++) {
            h = Math.max(h, lay(kids.get(from + i), cx, y, widths[i], clip, place));
            cx += widths[i] + gap;
        }
        return h;
    }

    /** How wide an element is of itself, in a row that does not stretch. */
    private int natural(ScreenDef.Element e, int w) {
        JsonObject o = e.json();
        return switch (e.type) {
            case "button" -> Math.min(w, Math.max(60, font.width(text(o, "label")) + 16 + (o.has("icon") ? 20 : 0)));
            case "item" -> {
                int size = num(o, "size", 16);
                yield o.has("label") || o.has("lines") || bool(o, "card", false) ? Math.min(w, 160) : size + 4;
            }
            case "head" -> num(o, "size", 16) + (o.has("label") ? 6 + font.width(text(o, "label")) : 0);
            case "text" -> Math.min(w, (int) Math.ceil(font.width(text(o, "text")) * (o.has("scale") ? o.get("scale").getAsDouble() : 1)) + 1);
            case "toggle" -> Math.min(w, font.width(text(o, "label")) + 30);
            case "image" -> Math.min(w, num(o, "width", num(o, "region_width", 16)));
            case "spacer" -> num(o, "width", 8);
            // layouts as wide as what they hold (0.1.132; before, every layout counted 120 in a row, and a row of
            // buttons in a footer was squeezed into it)
            case "row" -> {
                int sum = 0, n = 0, gap = num(o, "gap", GAP);
                for (ScreenDef.Element k : visible(e.children())) {
                    int fw = num(k.json(), "width", 0);
                    sum += Math.max(fw > 0 ? fw : natural(k, w), minWidth(k, w));
                    n++;
                }
                yield Math.min(w, sum + gap * Math.max(0, n - 1));
            }
            case "column", "list", "panel" -> {
                int most = 0;
                for (ScreenDef.Element k : visible(e.children())) {
                    int fw = num(k.json(), "width", 0);
                    most = Math.max(most, Math.max(fw > 0 ? fw : natural(k, w), minWidth(k, w)));
                }
                int pad = e.type.equals("column") ? 0 : 12;
                if (e.type.equals("panel") && o.has("title")) most = Math.max(most, font.width(ScreenWidgets.bold(text(o, "title"))));
                yield Math.min(w, Math.max(most + pad, e.type.equals("column") ? 0 : 40));
            }
            case "grid" -> {
                int cols = Mth.clamp(num(o, "columns", 2), 1, 16), gap = num(o, "gap", GAP), most = 0;
                for (ScreenDef.Element k : visible(e.children())) most = Math.max(most, Math.max(natural(k, w), minWidth(k, w)));
                yield Math.min(w, cols * most + gap * (cols - 1));
            }
            default -> Math.min(w, 120);
        };
    }

    /** The least width a button needs to show its label whole: the label, its padding and its icon. */
    private int buttonMin(Component label, boolean icon) {
        return Math.max(20, font.width(label) + (icon ? 30 : 12));
    }

    /**
     * The least width an element needs so that no label of it is cut (0.1.132): a button's label with its padding
     * and icon, a toggle's or a slider's label, a choice's widest option, a layout's widest child. Texts wrap and
     * take what they are given down to 40.
     */
    private int minWidth(ScreenDef.Element e, int w) {
        JsonObject o = e.json();
        return switch (e.type) {
            case "button" -> buttonMin(text(o, "label"), o.has("icon"));
            case "toggle" -> font.width(text(o, "label")) + 26;
            case "slider" -> {
                Component label = text(o, "label");
                int decimals = num(o, "decimals", 0);
                String most = String.format(Locale.ROOT, "%." + Math.max(decimals, e.step() > 0 && e.step() < 1 ? 1 : 0) + "f", Math.max(Math.abs(e.min()), Math.abs(e.max())));
                int value = font.width((e.min() < 0 ? "-" : "") + most);
                yield (label.getString().isEmpty() ? 0 : font.width(label) + font.width(": ")) + value + 8;
            }
            case "choice" -> {
                Component label = text(o, "label");
                int widest = 0;
                for (String id : e.options()) widest = Math.max(widest, font.width(optionLabel(e, id)));
                if ("row".equals(str(o, "style", "cycle"))) yield Math.max(font.width(label), widest + 12);
                yield (label.getString().isEmpty() ? 0 : font.width(label) + font.width(": ")) + widest + 12;
            }
            case "text" -> Math.min(40, natural(e, w));
            case "item", "head", "image", "spacer" -> natural(e, w);
            case "input" -> Math.max(40, o.has("label") ? Math.min(font.width(text(o, "label")), 120) : 0);
            case "row", "column", "list", "grid" -> {
                int most = 0;
                for (ScreenDef.Element k : visible(e.children())) most = Math.max(most, minWidth(k, w));
                yield most + (e.type.equals("list") ? 10 : 0);
            }
            case "panel" -> {
                int most = o.has("title") ? font.width(ScreenWidgets.bold(text(o, "title"))) : 0;
                for (ScreenDef.Element k : visible(e.children())) most = Math.max(most, minWidth(k, w));
                yield most + 12;
            }
            case "tabs" -> {
                int most = 0;
                for (ScreenDef.Element t : visible(e.children())) {
                    most = Math.max(most, font.width(text(t.json(), "label")) + 12);
                    for (ScreenDef.Element k : visible(t.children())) most = Math.max(most, minWidth(k, w));
                }
                yield most;
            }
            default -> 10;
        };
    }

    /** How many of {@code n} pieces of at least {@code need} each fit on a line {@code w} wide, {@code gap} apart (1 at the least). */
    private static int perLine(int n, int need, int w, int gap) {
        int k = Math.max(1, n);
        while (k > 1 && (w - gap * (k - 1)) / k < need) k--;
        return k;
    }

    private String key(ScreenDef.Element e) {
        return e.id;
    }

    private AbstractWidget widget(String key, Supplier<AbstractWidget> make) {
        AbstractWidget w = widgets.get(key);
        if (w == null) {
            w = make.get();
            widgets.put(key, w);
            addWidget(w);
        }
        return w;
    }

    private void place(AbstractWidget w, @Nullable ScreenDef.Element e, int x, int y, int width, int height, Rect clip) {
        w.setX(x);
        w.setY(y);
        w.setWidth(width);
        w.setHeight(height);
        w.visible = clip.overlaps(x, y, width, height);
        if (e != null) w.active = e.usable();
        clipOf.put(w, clip);
        if (e != null) elementOf.put(w, e.id);
    }

    /** Lays out one element at (x, y), {@code w} wide; returns its height. Records it only when {@code place}. */
    private int lay(ScreenDef.Element e, int x, int y, int w, @Nullable Rect clip, boolean place) {
        JsonObject o = e.json();
        int fixedW = num(o, "width", 0);
        // a width of its own, but never narrower than its label needs (0.1.132)
        if (fixedW > 0 && !e.type.equals("image")) w = Math.min(w, Math.max(fixedW, minWidth(e, w)));
        switch (e.type) {
            case "text" -> {
                double scale = o.has("scale") ? o.get("scale").getAsDouble() : 1;
                List<FormattedCharSequence> split = font.split(text(o, "text"), Math.max(10, (int) (w / scale)));
                int lh = (int) Math.round(10 * scale);
                int h = Math.max(lh, split.size() * lh) - 1;
                if (place) nodes.add(new Node(e, "text", x, y, w, h, clip, split));
                return h;
            }
            case "button" -> {
                List<Component> ls = lines(o);
                JsonObject picture = ScreenDef.isPicture(o.get("icon")) ? o.getAsJsonObject("icon") : null;
                ItemStack icon = picture == null && o.has("icon") ? stack(o.get("icon")) : null;
                int h = ScreenWidgets.CardButton.heightFor(font, w, icon != null || picture != null, ls);
                if (place) {
                    ScreenWidgets.CardButton b = (ScreenWidgets.CardButton) widget(key(e), () -> {
                        ScreenWidgets.CardButton nb = new ScreenWidgets.CardButton(0, 0, 10, 10, text(o, "label"), press -> act(e, e.actions(), press));
                        nb.icon = icon;
                        nb.picture = picture;
                        nb.lines = ls;
                        nb.style = str(o, "style", "normal");
                        tooltip(nb, o);
                        return nb;
                    });
                    place(b, e, x, y, w, h, clip);
                }
                return h;
            }
            case "item" -> {
                ItemStack stack = stack(o.get("item"));
                int size = num(o, "size", 16);
                Component label = o.has("label") ? text(o, "label") : null;
                List<Component> ls = lines(o);
                boolean card = bool(o, "card", false);
                boolean wide = card || label != null || !ls.isEmpty();
                int cellW = wide ? w : Math.min(w, size + 4);
                // 0.1.152: line_rows (the rows each line takes, cut or padded: cards of a set alike), dim, accent
                int[] rows = rows(o);
                int h = wide ? ScreenWidgets.ItemSlot.heightFor(font, w, size, ls, rows) : size + 4;
                if (place && stack != null) {
                    ScreenWidgets.ItemSlot slot = (ScreenWidgets.ItemSlot) widget(key(e), () -> {
                        ScreenWidgets.ItemSlot ns = new ScreenWidgets.ItemSlot(0, 0, 10, 10, stack, label, ls, card, size,
                                !e.actions().isEmpty(), press -> act(e, e.actions(), press));
                        ns.rows = rows;
                        ns.dim = bool(o, "dim", false);
                        ns.accent = o.has("accent") ? ScreenDef.colour(o.get("accent"), 0) & 0xFFFFFF : 0;
                        return ns;
                    });
                    place(slot, e, x + (wide ? 0 : Math.max(0, (w - cellW) / 2)), y, cellW, h, clip);
                }
                return h;
            }
            case "image" -> {
                int rw = num(o, "region_width", num(o, "width", 16)), rh = num(o, "region_height", num(o, "height", 16));
                int dw = num(o, "width", rw), dh = num(o, "height", rh);
                if (dw > w) {
                    dh = Math.max(1, dh * w / Math.max(1, dw));
                    dw = w;
                }
                if (place) nodes.add(new Node(e, "image", x, y, dw, dh, clip, null));
                return dh;
            }
            case "head" -> {
                int size = num(o, "size", 16);
                // 0.1.152: who the face is, worked out at layout, not each frame
                if (place) nodes.add(new Node(e, "head", x, y, w, size, clip, who(o)));
                return size;
            }
            case "bar" -> {
                int bh = num(o, "height", 10);
                boolean labelAbove = o.has("label") && bh < 9;
                int h = bh + (labelAbove ? 11 : 0);
                if (place) nodes.add(new Node(e, "bar", x, y, w, h, clip, labelAbove));
                return h;
            }
            case "input" -> {
                int labelH = o.has("label") ? 11 : 0;
                int lines = Mth.clamp(num(o, "lines", 1), 1, 12);
                int boxH = lines > 1 ? lines * 9 + 8 : 18;
                if (place) {
                    if (labelH > 0) nodes.add(new Node(e, "label", x, y, w, 10, clip, text(o, "label")));
                    Map<String, Object> mine = values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>());
                    String value = String.valueOf(mine.getOrDefault(e.id, ""));
                    int max = e.maxLength();
                    Component hint = o.has("hint") ? text(o, "hint") : Component.empty();
                    if (lines > 1) {
                        ScreenWidgets.TextArea area = (ScreenWidgets.TextArea) widget(key(e), () -> {
                            ScreenWidgets.TextArea a = new ScreenWidgets.TextArea(font, 0, 0, 10, 10, hint, text(o, "label"));
                            a.setCharacterLimit(max);
                            a.setValue(value);
                            a.setValueListener(t -> typed(e, t));
                            tooltip(a, o);
                            return a;
                        });
                        place(area, e, x, y + labelH, w, boxH, clip);
                    } else {
                        int boxWidth = Math.max(10, w - 6);
                        EditBox box = (EditBox) widget(key(e), () -> {
                            // made as wide as it will be placed: a box takes its first text scrolled to its end for the
                            // width it has then, and one made narrow showed only the last character of a value it
                            // was given (the text a player had typed, after the server drew the screen again)
                            EditBox b = new EditBox(font, 0, 0, boxWidth, 12, text(o, "label"));
                            b.setBordered(false);
                            b.setMaxLength(max);
                            // a numeric input (0.1.117) takes digits and nothing else: a letter, a sign or a point is refused as typed
                            if (o.has("numeric") && o.get("numeric").isJsonPrimitive() && o.get("numeric").getAsBoolean()) {
                                b.setFilter(t -> t.chars().allMatch(ch -> ch >= '0' && ch <= '9'));
                            }
                            b.setValue(value);
                            b.setHint(hint.copy().withStyle(ChatFormatting.DARK_GRAY));
                            b.setResponder(t -> typed(e, t));
                            tooltip(b, o);
                            return b;
                        });
                        place(box, e, x + 4, y + labelH + 4, w - 6, 12, clip);
                        box.setEditable(e.usable());
                    }
                }
                return labelH + boxH;
            }
            case "toggle" -> {
                if (place) {
                    Map<String, Object> mine = values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>());
                    ScreenWidgets.Toggle t = (ScreenWidgets.Toggle) widget(key(e), () -> {
                        ScreenWidgets.Toggle nt = new ScreenWidgets.Toggle(0, 0, 10, 10, text(o, "label"), Boolean.TRUE.equals(mine.get(e.id)), press -> toggled(e));
                        tooltip(nt, o);
                        return nt;
                    });
                    t.value = Boolean.TRUE.equals(mine.get(e.id));
                    place(t, e, x, y, w, 20, clip);
                }
                return 20;
            }
            case "choice" -> {
                boolean rowStyle = "row".equals(str(o, "style", "cycle"));
                List<String> ids = e.options();
                Map<String, Object> mine = values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>());
                String now = String.valueOf(mine.getOrDefault(e.id, ids.isEmpty() ? "" : ids.get(0)));
                if (!rowStyle) {
                    if (place) {
                        ScreenWidgets.CardButton c = (ScreenWidgets.CardButton) widget(key(e), () -> {
                            ScreenWidgets.CardButton nb = new ScreenWidgets.CardButton(0, 0, 10, 10, Component.empty(), press -> cycle(e, press.right() ? -1 : 1));
                            tooltip(nb, o);
                            return nb;
                        });
                        Component label = text(o, "label");
                        Component option = optionLabel(e, now);
                        c.setMessage(label.getString().isEmpty() ? option : Component.empty().append(label).append(": ").append(option));
                        place(c, e, x, y, w, 20, clip);
                    }
                    return 20;
                }
                int labelH = o.has("label") ? 11 : 0;
                // as many options to a line as fit with their labels whole (0.1.132)
                int widest = 0;
                for (String id : ids) widest = Math.max(widest, buttonMin(optionLabel(e, id), false));
                int per = perLine(ids.size(), widest, w, GAP);
                int lines = Math.max(1, (ids.size() + per - 1) / per);
                if (place) {
                    if (labelH > 0) nodes.add(new Node(e, "label", x, y, w, 10, clip, text(o, "label")));
                    for (int i = 0; i < ids.size(); i++) {
                        String opt = ids.get(i);
                        int row = i / per, col = i % per, inRow = Math.min(per, ids.size() - row * per);
                        int each = Math.max(10, (w - GAP * (inRow - 1)) / inRow);
                        ScreenWidgets.CardButton seg = (ScreenWidgets.CardButton) widget(key(e) + "/" + opt, () -> {
                            ScreenWidgets.CardButton nb = new ScreenWidgets.CardButton(0, 0, 10, 10, optionLabel(e, opt), press -> choose(e, opt));
                            tooltip(nb, o);
                            return nb;
                        });
                        seg.selected(opt.equals(now));
                        place(seg, e, x + col * (each + GAP), y + labelH + row * (20 + GAP), col == inRow - 1 ? w - col * (each + GAP) : each, 20, clip);
                    }
                }
                return labelH + lines * 20 + (lines - 1) * GAP;
            }
            case "slider" -> {
                if (place) {
                    Map<String, Object> mine = values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>());
                    double v = mine.get(e.id) instanceof Number n ? n.doubleValue() : e.min();
                    ScreenWidgets.Slider s = (ScreenWidgets.Slider) widget(key(e), () -> {
                        ScreenWidgets.Slider ns = new ScreenWidgets.Slider(0, 0, 10, 20, text(o, "label"), e.min(), e.max(), e.step(), num(o, "decimals", 0), v, accent(),
                                d -> values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>()).put(e.id, d), () -> changed(e));
                        tooltip(ns, o);
                        return ns;
                    });
                    place(s, e, x, y, w, 20, clip);
                }
                return 20;
            }
            case "row" -> {
                return row(e.children(), x, y, w, clip, place, str(o, "align", "stretch"), num(o, "gap", GAP));
            }
            case "column" -> {
                return column(e.children(), x, y, w, clip, place, num(o, "gap", GAP));
            }
            case "grid" -> {
                int cols = Mth.clamp(num(o, "columns", 2), 1, 16), gap = num(o, "gap", GAP);
                List<ScreenDef.Element> kids = visible(e.children());
                // fewer columns where a child's label would not fit in one (0.1.132)
                int need = 0;
                for (ScreenDef.Element k : kids) need = Math.max(need, minWidth(k, w));
                cols = perLine(cols, need, w, gap);
                int cw = Math.max(10, (w - gap * (cols - 1)) / cols);
                int h = 0;
                for (int r = 0; r * cols < kids.size(); r++) {
                    int rh = 0;
                    for (int c = 0; c < cols && r * cols + c < kids.size(); c++) {
                        rh = Math.max(rh, lay(kids.get(r * cols + c), x + c * (cw + gap), y + h, cw, clip, place));
                    }
                    h += rh + gap;
                }
                return Math.max(0, h - gap);
            }
            case "panel" -> {
                boolean title = o.has("title") && !text(o, "title").getString().isEmpty();
                int at = nodes.size();
                int inner = column(e.children(), x + 6, y + 6 + (title ? 13 : 0), w - 12, clip, place, num(o, "gap", GAP));
                int h = 6 + (title ? 13 : 0) + inner + 6;
                if (place) nodes.add(Math.min(at, nodes.size()), new Node(e, "panel", x, y, w, h, clip, title ? text(o, "title") : null));
                return h;
            }
            case "list" -> {
                int h = Mth.clamp(num(o, "height", 100), 20, 2000);
                if (!place) return h;
                Rect view = new Rect(x, y, w, h);
                Rect inner = clip == null ? view : clip.intersect(view);
                int content = column(e.children(), 0, 0, w - 10, null, false, num(o, "gap", GAP)) + 6;
                double s = Mth.clamp(scroll.getOrDefault(e.id, 0.0), 0, Math.max(0, content - h));
                scroll.put(e.id, s);
                nodes.add(new Node(e, "list", x, y, w, h, clip, null));
                regions.add(new Region(e.id, view, inner, content));
                column(e.children(), x + 3, y + 3 - (int) s, w - 10, inner, true, num(o, "gap", GAP));
                return h;
            }
            case "tabs" -> {
                List<ScreenDef.Element> tabs = visible(e.children());
                if (tabs.isEmpty()) return 0;
                String chosen = tabChoice.getOrDefault(e.id, str(o, "value", tabs.get(0).id));
                ScreenDef.Element current = tabs.get(0);
                for (ScreenDef.Element t : tabs) if (t.id.equals(chosen)) current = t;
                // as many tabs to a line as fit with their labels whole (0.1.132)
                int n = tabs.size(), widest = 0;
                for (ScreenDef.Element t : tabs) widest = Math.max(widest, buttonMin(text(t.json(), "label"), false));
                int per = perLine(n, widest, w, 2);
                int lines = (n + per - 1) / per;
                int headsH = lines * 18 + (lines - 1) * 2;
                if (place) {
                    for (int i = 0; i < n; i++) {
                        ScreenDef.Element t = tabs.get(i);
                        int row = i / per, col = i % per, inRow = Math.min(per, n - row * per);
                        int each = Math.max(10, (w - 2 * (inRow - 1)) / inRow);
                        ScreenWidgets.CardButton head = (ScreenWidgets.CardButton) widget(key(e) + "/tab/" + t.id, () -> new ScreenWidgets.CardButton(0, 0, 10, 10, text(t.json(), "label"), press -> {
                            tabChoice.put(e.id, t.id);
                            relayout(false);
                        }));
                        head.selected(t == current);
                        place(head, t, x + col * (each + 2), y + row * 20, col == inRow - 1 ? w - col * (each + 2) : each, 18, clip);
                    }
                }
                return headsH + GAP + column(current.children(), x, y + headsH + GAP, w, clip, place, num(current.json(), "gap", GAP));
            }
            case "spacer" -> {
                return num(o, "height", 6);
            }
            case "separator" -> {
                if (place) nodes.add(new Node(e, "separator", x, y, w, 7, clip, null));
                return 7;
            }
            default -> {
                return 0;
            }
        }
    }

    private void tooltip(AbstractWidget w, JsonObject o) {
        if (o.has("tooltip")) w.setTooltip(net.minecraft.client.gui.components.Tooltip.create(text(o, "tooltip")));
    }

    private Component optionLabel(ScreenDef.Element e, String id) {
        JsonElement opts = e.json().get("options");
        if (opts != null && opts.isJsonArray()) for (JsonElement opt : opts.getAsJsonArray()) {
            if (opt.isJsonObject() && id.equals(str(opt.getAsJsonObject(), "id", ""))) return text(opt.getAsJsonObject(), "label");
        }
        return Component.literal(id);
    }

    @Nullable
    static ItemStack stack(@Nullable JsonElement spec) {
        if (spec == null || !spec.isJsonObject()) return null;
        JsonObject o = spec.getAsJsonObject();
        ResourceLocation id = ResourceLocation.tryParse(str(o, "id", ""));
        Item item = id == null ? null : ForgeRegistries.ITEMS.getValue(id);
        if (item == null || item == Items.AIR) return null;
        ItemStack stack = new ItemStack(item, Math.max(1, num(o, "count", 1)));
        String nbt = str(o, "nbt", "");
        if (!nbt.isEmpty()) {
            try {
                stack.setTag(TagParser.parseTag(nbt));
            } catch (Exception ignored) {
                // checked by the server
            }
        }
        return stack;
    }

    // ------------------------------------------------------------------ values and actions

    private void typed(ScreenDef.Element e, String text) {
        values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>()).put(e.id, text);
        if (!e.onChange().isEmpty()) typed.put(e.id, System.currentTimeMillis());
    }

    private void cycle(ScreenDef.Element e, int by) {
        List<String> ids = e.options();
        if (ids.isEmpty()) return;
        Map<String, Object> mine = values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>());
        int at = Math.max(0, ids.indexOf(String.valueOf(mine.get(e.id))));
        mine.put(e.id, ids.get(Math.floorMod(at + by, ids.size())));
        relayout(false);
        changed(e);
    }

    private void choose(ScreenDef.Element e, String option) {
        values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>()).put(e.id, option);
        relayout(false);
        changed(e);
    }

    /** A toggle was pressed. */
    private void toggled(ScreenDef.Element e) {
        Map<String, Object> mine = values.computeIfAbsent(screen.id, k -> new LinkedHashMap<>());
        mine.put(e.id, !Boolean.TRUE.equals(mine.get(e.id)));
        relayout(false);
        changed(e);
    }

    /** An input's value changed: its {@code on_change} actions run. */
    private void changed(ScreenDef.Element e) {
        if (ended || e.onChange().isEmpty() || !e.usable()) return;
        act(e, e.onChange(), new ScreenWidgets.Press(false, false), true);
    }

    private void act(ScreenDef.Element source, JsonArray actions, ScreenWidgets.Press press) {
        act(source, actions, press, false);
    }

    /** Runs an element's actions on the client, in order. */
    private void act(ScreenDef.Element source, JsonArray actions, ScreenWidgets.Press press, boolean change) {
        if (ended || minecraft == null || minecraft.player == null || !source.usable()) return;
        boolean close = false;
        String open = null;
        for (JsonElement ae : actions) {
            if (!ae.isJsonObject()) continue;
            JsonObject a = ae.getAsJsonObject();
            switch (str(a, "type", "")) {
                case "submit" -> {
                    send(source, a, press, change);
                    if (bool(a, "close", false)) close = true;
                }
                case "close" -> close = true;
                case "open" -> open = str(a, "screen", "");
                case "command" -> {
                    String command = template(str(a, "command", ""));
                    // sent as the player's own command: the server checks it as if it were typed
                    if (!command.isEmpty()) minecraft.player.connection.sendCommand(command);
                    ServerScreenClient.commands++;
                }
                case "suggest" -> {
                    String command = str(a, "command", "");
                    minecraft.setScreen(new ChatScreen(command.startsWith("/") ? command : "/" + command));
                    return;
                }
                case "copy" -> minecraft.keyboardHandler.setClipboard(str(a, "text", ""));
                case "url" -> {
                    String url = str(a, "url", "");
                    String lower = url.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("https://") || lower.startsWith("http://")) {
                        suspended = true;
                        ConfirmLinkScreen.confirmLinkNow(url, this, false);
                        return;
                    }
                }
                case "sound" -> {
                    ResourceLocation id = ResourceLocation.tryParse(str(a, "sound", ""));
                    if (id != null) {
                        SoundEvent registered = ForgeRegistries.SOUND_EVENTS.getValue(id);
                        SoundEvent sound = registered != null ? registered : SoundEvent.createVariableRangeEvent(id);
                        float pitch = a.has("pitch") ? a.get("pitch").getAsFloat() : 1, volume = a.has("volume") ? a.get("volume").getAsFloat() : 1;
                        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
                    }
                }
                default -> {
                }
            }
            if (ended || minecraft.screen != this) return;
        }
        if (open != null) {
            ScreenDef.Screen next = def.screen(open);
            if (next != null) {
                ScreenNet.NET.toServer(new ScreenNet.Navigate(session, version, open));
                // the way back through carried screens, kept as the server keeps it (0.1.132)
                if (trail.contains(open)) {
                    while (!trail.isEmpty() && !trail.pollLast().equals(open)) {
                        // dropped down to it
                    }
                } else {
                    trail.addLast(screen.id);
                    while (trail.size() > ScreenDef.MAX_SCREENS) trail.pollFirst();
                }
                screen = next;
                dropWidgets();
                focusKey = null;
                super.setFocused(null);
                relayout(true);
                return;
            }
        }
        if (close) onClose();
    }

    // ------------------------------------------------------------------ the way back (0.1.132)

    /**
     * Whether the screen on display shows Back: the server answers it, the screen allows it, and there is a carried
     * screen before it (unless the screen has a button of its own that goes there) or a screen it was opened from.
     */
    boolean canGoBack() {
        if (!backOk || !ScreenDef.backAllowed(screen)) return false;
        if (!trail.isEmpty()) return !opensItself(trail.peekLast());
        return backTo != null;
    }

    /** Whether a usable element of the screen on display opens that screen (a Back of the host's own). */
    private boolean opensItself(String target) {
        for (ScreenDef.Element e : screen.elements()) {
            if (!e.usable()) continue;
            for (JsonElement a : e.actions()) {
                if (a.isJsonObject() && "open".equals(str(a.getAsJsonObject(), "type", "")) && target.equals(str(a.getAsJsonObject(), "screen", ""))) return true;
            }
        }
        return false;
    }

    private static Component backLabel() {
        return Component.literal("« ").append(Component.translatable("gui.back"));
    }

    /** The title of where Back goes, or null. */
    @Nullable
    private Component backTarget() {
        if (!trail.isEmpty()) {
            ScreenDef.Screen to = def.screen(trail.peekLast());
            return to == null ? null : text(to.json(), "title");
        }
        return backTo;
    }

    /** Back: to the carried screen before this one at once, or the server opens the screen this one was opened from. */
    private void back() {
        if (ended || minecraft == null || backAsked != 0 || !canGoBack()) return;
        ServerScreenClient.backs++;
        ScreenNet.NET.toServer(new ScreenNet.Back(session, version, screen.id));
        if (!trail.isEmpty()) {
            ScreenDef.Screen next = def.screen(trail.pollLast());
            if (next == null) return;
            screen = next;
            dropWidgets();
            focusKey = null;
            super.setFocused(null);
            relayout(true);
            return;
        }
        backAsked = System.currentTimeMillis();
        relayout(false);
    }

    /** {@code $(id)} filled in from the inputs, as in a 1.21.6 dialog's command template. */
    private String template(String command) {
        String out = command.startsWith("/") ? command.substring(1) : command;
        Map<String, Object> mine = values.getOrDefault(screen.id, Map.of());
        for (Map.Entry<String, Object> v : mine.entrySet()) {
            Object value = v.getValue();
            String text = value instanceof Double d ? (d == Math.rint(d) ? String.valueOf(d.longValue()) : String.valueOf(d)) : String.valueOf(value);
            out = out.replace("$(" + v.getKey() + ")", text.replace("\n", " "));
        }
        return out;
    }

    private void send(ScreenDef.Element source, JsonObject submit, ScreenWidgets.Press press, boolean change) {
        Map<String, Object> mine = values.getOrDefault(screen.id, Map.of());
        Map<String, Object> out = new LinkedHashMap<>();
        if (change) {
            if (mine.containsKey(source.id)) out.put(source.id, mine.get(source.id));
        } else {
            List<String> ids = new ArrayList<>();
            if (submit.has("values") && submit.get("values").isJsonArray()) {
                for (JsonElement v : submit.getAsJsonArray("values")) ids.add(v.getAsString());
            } else {
                for (ScreenDef.Element in : screen.inputs()) ids.add(in.id);
            }
            for (String id : ids) {
                ScreenDef.Element in = screen.element(id);
                if (in != null && in.isInput() && in.usable() && mine.containsKey(id)) out.put(id, mine.get(id));
            }
        }
        int flags = (press.right() ? ScreenNet.FLAG_RIGHT : 0) | (press.shift() ? ScreenNet.FLAG_SHIFT : 0);
        ScreenNet.NET.toServer(new ScreenNet.Event(session, version, screen.id, source.id, change ? ScreenNet.KIND_CHANGE : ScreenNet.KIND_SUBMIT, flags, out));
        ServerScreenClient.events++;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        int accent = accent();
        DashboardTheme.panel(g, left, top, panelW, panelH);
        DashboardTheme.header(g, left, top, panelW, headerH, accent);
        JsonObject sj = screen.json();
        int titleRoom = panelW - 20 - (headerClose ? 20 : 0);
        Component titleText = text(sj, "title"), subtitleText = text(sj, "subtitle");
        if (titleText != titleFor || subtitleText != subtitleFor || titleRoom != titleWidth) {
            titleFor = titleText;
            subtitleFor = subtitleText;
            titleWidth = titleRoom;
            titleLines = font.split(ScreenWidgets.bold(titleText), Math.max(20, titleRoom));
            subtitleLines = font.split(subtitleText, Math.max(20, titleRoom));
        }
        if (!titleLines.isEmpty()) g.drawString(font, titleLines.get(0), left + 10, top + 8, DashboardTheme.TEXT, false);
        if (headerH > 24 && !subtitleLines.isEmpty()) g.drawString(font, subtitleLines.get(0), left + 10, top + 20, DashboardTheme.MUTED, false);
        if (footerH > 0) g.fill(left, footerTop, left + panelW, footerTop + 1, DashboardTheme.LINE);

        Rect clip = null;
        for (Node n : nodes) {
            clip = scissor(g, clip, n.clip);
            drawNode(g, n);
        }
        for (Map.Entry<String, AbstractWidget> e : widgets.entrySet()) {
            AbstractWidget w = e.getValue();
            if (!w.visible) continue;
            Rect c = clipOf.get(w);
            clip = scissor(g, clip, c);
            if (w instanceof EditBox box) DashboardTheme.field(g, box);
            boolean in = c == null || c.contains(mouseX, mouseY);
            w.render(g, in ? mouseX : -10000, in ? mouseY : -10000, partialTick);
        }
        if (clip != null) g.disableScissor();
        for (Region r : regions) {
            if (r.max() <= 0 || r.seen.w <= 0 || r.seen.h <= 0) continue;
            g.enableScissor(r.seen.x, r.seen.y, r.seen.x + r.seen.w, r.seen.y + r.seen.h);
            int trackX = r.id.isEmpty() ? left + panelW - 6 : r.view.x + r.view.w - 5;
            int trackY = r.view.y + 2, trackH = r.view.h - 4;
            int thumbH = Math.max(12, trackH * r.view.h / Math.max(1, r.content));
            int thumbY = trackY + (int) ((trackH - thumbH) * (scroll.getOrDefault(r.id, 0.0) / r.max()));
            g.fill(trackX, trackY, trackX + 3, trackY + trackH, DashboardTheme.LINE);
            g.fill(trackX, thumbY, trackX + 3, thumbY + thumbH, dragging == r ? DashboardTheme.TEXT : DashboardTheme.MUTED);
            g.disableScissor();
        }
        tooltips(g, mouseX, mouseY);
    }

    @Nullable
    private Rect scissor(GuiGraphics g, @Nullable Rect current, @Nullable Rect wanted) {
        if (java.util.Objects.equals(current, wanted)) return current;
        if (current != null) g.disableScissor();
        if (wanted != null) g.enableScissor(wanted.x, wanted.y, wanted.x + wanted.w, wanted.y + wanted.h);
        return wanted;
    }

    @SuppressWarnings("unchecked")
    private void drawNode(GuiGraphics g, Node n) {
        JsonObject o = n.el.json();
        switch (n.kind) {
            case "text" -> {
                double scale = o.has("scale") ? o.get("scale").getAsDouble() : 1;
                String align = str(o, "align", "left");
                int lh = (int) Math.round(10 * scale);
                int y = n.y;
                int colour = o.has("color") ? ScreenDef.colour(o.get("color"), DashboardTheme.TEXT) : DashboardTheme.TEXT;
                for (FormattedCharSequence line : (List<FormattedCharSequence>) n.data) {
                    int lw = (int) (font.width(line) * scale);
                    int x = switch (align) {
                        case "center" -> n.x + (n.w - lw) / 2;
                        case "right" -> n.x + n.w - lw;
                        default -> n.x;
                    };
                    g.pose().pushPose();
                    g.pose().translate(x, y, 0);
                    g.pose().scale((float) scale, (float) scale, 1);
                    g.drawString(font, line, 0, 0, colour, false);
                    g.pose().popPose();
                    y += lh;
                }
            }
            case "label" -> g.drawString(font, (Component) n.data, n.x, n.y, DashboardTheme.MUTED, false);
            case "image" -> {
                if (o.has("url") || o.has("fit")) {   // 0.1.139: a picture from a link, or a texture fitted to its box
                    ScreenPictures.draw(g, o, n.x, n.y, n.w, n.h);
                    return;
                }
                ResourceLocation tex = ResourceLocation.tryParse(str(o, "texture", ""));
                if (tex == null) return;
                int rw = num(o, "region_width", num(o, "width", 16)), rh = num(o, "region_height", num(o, "height", 16));
                int tw = num(o, "texture_width", Math.max(rw, 1)), th = num(o, "texture_height", Math.max(rh, 1));
                float u = o.has("u") ? o.get("u").getAsFloat() : 0, v = o.has("v") ? o.get("v").getAsFloat() : 0;
                RenderSystem.enableBlend();
                g.blit(tex, n.x, n.y, n.w, n.h, u, v, rw, rh, tw, th);
                RenderSystem.disableBlend();
            }
            case "head" -> {
                int size = n.h;
                PlayerFaceRenderer.draw(g, ScreenHeads.skin(n.data instanceof ScreenHeads.Who face ? face : who(o)), n.x, n.y, size);
                if (o.has("label")) g.drawString(font, text(o, "label"), n.x + size + 6, n.y + (size - 8) / 2, DashboardTheme.TEXT, false);
            }
            case "bar" -> {
                boolean above = (Boolean) n.data;
                int y = n.y;
                if (above) {
                    g.drawString(font, text(o, "label"), n.x, y, DashboardTheme.MUTED, false);
                    y += 11;
                }
                int bh = n.h - (above ? 11 : 0);
                double max = o.has("max") ? o.get("max").getAsDouble() : 1, value = o.has("value") ? o.get("value").getAsDouble() : 0;
                double f = max > 0 ? Mth.clamp(value / max, 0, 1) : 0;
                int colour = o.has("color") ? ScreenDef.colour(o.get("color"), accent()) : accent();
                g.fill(n.x, y, n.x + n.w, y + bh, DashboardTheme.FIELD_EDGE);
                g.fill(n.x + 1, y + 1, n.x + n.w - 1, y + bh - 1, DashboardTheme.FIELD);
                g.fill(n.x + 1, y + 1, n.x + 1 + (int) Math.round((n.w - 2) * f), y + bh - 1, colour);
                if (!above && o.has("label")) {
                    Component label = text(o, "label");
                    g.drawString(font, label, n.x + (n.w - font.width(label)) / 2, y + (bh - 8) / 2, 0xFFFFFFFF, true);
                }
            }
            case "panel" -> {
                DashboardTheme.card(g, n.x, n.y, n.w, n.h);
                if (n.data != null) g.drawString(font, ScreenWidgets.bold((Component) n.data), n.x + 6, n.y + 6, DashboardTheme.TEXT, false);
            }
            case "list" -> {
                g.fill(n.x, n.y, n.x + n.w, n.y + n.h, DashboardTheme.LINE);
                g.fill(n.x + 1, n.y + 1, n.x + n.w - 1, n.y + n.h - 1, DashboardTheme.CARD_ALT);
            }
            case "separator" -> g.fill(n.x, n.y + 3, n.x + n.w, n.y + 4, DashboardTheme.LINE);
            default -> {
            }
        }
    }

    /**
     * Who a face is: the player list's skin, else the skin the server sent, else the account's own (0.1.152,
     * {@link ScreenHeads}; before, anyone not in the player list was a head item made every frame, which never kept the
     * skin its lookup found: a default face).
     */
    private static ScreenHeads.Who who(JsonObject o) {
        return ScreenHeads.Who.of(str(o, "player", ""), str(o, "uuid", ""), str(o, "textures", ""), str(o, "signature", ""));
    }

    private void tooltips(GuiGraphics g, int mouseX, int mouseY) {
        // an item's own tooltip, unless the element gave one of its own
        for (Map.Entry<AbstractWidget, String> e : elementOf.entrySet()) {
            if (!(e.getKey() instanceof ScreenWidgets.ItemSlot slot) || !slot.visible || !slot.isMouseOver(mouseX, mouseY)) continue;
            ScreenDef.Element el = screen.element(e.getValue());
            // 0.1.152: a card of fixed rows shows its own tooltip (its whole text) anywhere over it
            boolean wholeCard = slot.rows != null && el != null && el.json().has("tooltip");
            if (slot.wide() && !slot.overItem(mouseX, mouseY) && !wholeCard) return;
            Rect c = clipOf.get(slot);
            if (c != null && !c.contains(mouseX, mouseY)) continue;
            if (el != null && el.json().has("tooltip")) g.renderTooltip(font, tooltipLines(text(el.json(), "tooltip")), mouseX, mouseY);
            else g.renderTooltip(font, slot.stack, mouseX, mouseY);
            return;
        }
        for (Node n : nodes) {
            if (!(mouseX >= n.x && mouseY >= n.y && mouseX < n.x + n.w && mouseY < n.y + n.h) || !n.clip.contains(mouseX, mouseY)) continue;
            if (n.kind.equals("text")) {
                Style style = styleAt(n, mouseX, mouseY);
                if (style != null && style.getHoverEvent() != null) {
                    g.renderComponentHoverEffect(font, style, mouseX, mouseY);
                    return;
                }
            }
            if (n.el.json().has("tooltip") && !n.kind.equals("panel") && !n.kind.equals("list")) {
                g.renderTooltip(font, tooltipLines(text(n.el.json(), "tooltip")), mouseX, mouseY);
                return;
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private Style styleAt(Node n, double mouseX, double mouseY) {
        JsonObject o = n.el.json();
        double scale = o.has("scale") ? o.get("scale").getAsDouble() : 1;
        int lh = (int) Math.round(10 * scale);
        List<FormattedCharSequence> lines = (List<FormattedCharSequence>) n.data;
        int index = (int) ((mouseY - n.y) / lh);
        if (index < 0 || index >= lines.size()) return null;
        FormattedCharSequence line = lines.get(index);
        int lw = (int) (font.width(line) * scale);
        String align = str(o, "align", "left");
        int x = switch (align) {
            case "center" -> n.x + (n.w - lw) / 2;
            case "right" -> n.x + n.w - lw;
            default -> n.x;
        };
        return font.getSplitter().componentStyleAtWidth(line, (int) ((mouseX - x) / scale));
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // the widgets, each only inside the area it is seen in
        for (AbstractWidget w : new ArrayList<>(widgets.values())) {
            if (!w.visible) continue;
            Rect c = clipOf.get(w);
            if (c != null && !c.contains(mouseX, mouseY)) continue;
            if (w.mouseClicked(mouseX, mouseY, button)) {
                setFocused(w);
                if (button == 0) setDragging(true);
                return true;
            }
        }
        // a scroll bar
        for (int i = regions.size() - 1; i >= 0; i--) {
            Region r = regions.get(i);
            if (r.max() <= 0) continue;
            int trackX = r.id.isEmpty() ? left + panelW - 7 : r.view.x + r.view.w - 6;
            if (mouseX >= trackX && mouseX < trackX + 6 && r.seen.contains(mouseX, mouseY)) {
                dragging = r;
                dragTo(r, mouseY);
                return true;
            }
        }
        // a click on a text's click event (a link, a command), as in chat
        for (Node n : nodes) {
            if (n.kind.equals("text") && mouseX >= n.x && mouseY >= n.y && mouseX < n.x + n.w && mouseY < n.y + n.h && n.clip.contains(mouseX, mouseY)) {
                Style style = styleAt(n, mouseX, mouseY);
                if (style != null && style.getClickEvent() != null) {
                    if (style.getClickEvent().getAction() == net.minecraft.network.chat.ClickEvent.Action.OPEN_URL) suspended = true;
                    if (handleComponentClicked(style)) return true;
                    suspended = false;
                }
            }
        }
        setFocused(null);
        return false;
    }

    private void dragTo(Region r, double mouseY) {
        double f = Mth.clamp((mouseY - r.view.y) / Math.max(1, r.view.h), 0, 1);
        scroll.put(r.id, f * r.max());
        relayout(false);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (dragging != null) {
            Region now = null;
            for (Region r : regions) if (r.id.equals(dragging.id)) now = r;
            if (now != null) dragTo(now, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging != null) {
            dragging = null;
            return true;
        }
        boolean wasDragging = isDragging();
        setDragging(false);
        GuiEventListener focused = getFocused();
        if (wasDragging && focused != null && focused.mouseReleased(mouseX, mouseY, button)) return true;
        return focused != null && focused.isMouseOver(mouseX, mouseY) && focused.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        // innermost first; an area at its end in the wheel's direction, or one that can't scroll, hands the wheel to the
        // area round it (scroll chaining), so the page moves without the pointer leaving a list or a text area
        for (AbstractWidget w : widgets.values()) {
            if (w.visible && w instanceof MultiLineEditBox area && area.isMouseOver(mouseX, mouseY)
                    && (!(area instanceof ScreenWidgets.TextArea t) || t.canScroll(delta))
                    && area.mouseScrolled(mouseX, mouseY, delta)) return true;
        }
        for (int i = regions.size() - 1; i >= 0; i--) {
            Region r = regions.get(i);
            if (r.max() <= 0 || !r.seen.contains(mouseX, mouseY)) continue;
            double s = scroll.getOrDefault(r.id, 0.0);
            if (delta > 0 ? s <= 0 : s >= r.max()) continue;
            scroll.put(r.id, Mth.clamp(s - delta * 18, 0, r.max()));
            relayout(false);
            return true;
        }
        return false;
    }

    /**
     * Whether the player is held still while this is open, where the client has InvMove (0.1.137,
     * {@code client.compat.invmove.InvMoveScreens}): unless the screen says {@code "walk": true}, and always while a text
     * input has the focus (the keys type into it).
     */
    public boolean holdsPlayerStill() {
        GuiEventListener focused = getFocused();
        return !ScreenDef.walkAllowed(screen) || focused instanceof EditBox || focused instanceof MultiLineEditBox;
    }

    @Override
    public void setFocused(@Nullable GuiEventListener listener) {
        super.setFocused(listener);
        focusKey = null;
        if (listener != null) for (Map.Entry<String, AbstractWidget> e : widgets.entrySet()) if (e.getValue() == listener) focusKey = e.getKey();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        GuiEventListener focused = getFocused();
        // Enter in a one-line input runs the first button of the footer that submits, as a form does
        if ((key == 257 || key == 335) && focused instanceof EditBox) {
            for (ScreenDef.Element e : screen.footer()) {
                ScreenDef.Element b = firstSubmit(e);
                if (b != null) {
                    act(b, b.actions(), new ScreenWidgets.Press(false, false));
                    return true;
                }
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Nullable
    private static ScreenDef.Element firstSubmit(ScreenDef.Element e) {
        if (!e.visible()) return null;
        if (e.type.equals("button") && e.usable() && e.sends(false)) return e;
        for (ScreenDef.Element c : e.children()) {
            ScreenDef.Element found = firstSubmit(c);
            if (found != null) return found;
        }
        return null;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return bool(screen.json(), "escape", true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(null);
    }

    @Override
    public void added() {
        super.added();
        suspended = false;
    }

    @Override
    public void removed() {
        super.removed();
        if (suspended) return;   // a link's confirmation over it: it comes back
        if (ServerScreenClient.view == this) ServerScreenClient.view = null;
        if (!silent && !ended) {
            ended = true;
            ScreenNet.NET.toServer(new ScreenNet.Closed(session));
            ServerScreenClient.closes++;
        }
        ended = true;
    }

    @Override
    public Component getTitle() {
        return text(screen.json(), "title");
    }

    // ------------------------------------------------------------------ for tests

    /** What the view holds: ids, values, texts, where each control is (GUI pixels). */
    Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("session", String.valueOf(session));
        out.put("version", String.valueOf(version));
        out.put("screen", screen.id);
        out.put("root", def.id());
        out.put("title", getTitle().getString());
        out.put("panel", left + " " + top + " " + panelW + " " + panelH);
        out.put("window", width + " " + height);
        for (ScreenDef.Element e : screen.elements()) {
            String k = "element." + e.id;
            out.put(k, e.type);
            JsonObject o = e.json();
            for (String f : new String[] {"text", "label", "tooltip"}) if (o.has(f)) out.put(k + "." + f, text(o, f).getString());
            if (o.has("lines") && o.get("lines").isJsonArray()) {
                StringBuilder lines = new StringBuilder();
                for (JsonElement l : o.getAsJsonArray("lines")) {
                    if (lines.length() > 0) lines.append(" | ");
                    lines.append(Component.Serializer.fromJson(l) == null ? l.toString() : Component.Serializer.fromJson(l).getString());
                }
                out.put(k + ".lines", lines.toString());
            }
            if (o.has("value") && !e.isInput()) out.put(k + ".value", str(o, "value", ""));
            if (o.has("max")) out.put(k + ".max", str(o, "max", ""));
            ItemStack item = o.has("item") ? stack(o.get("item")) : null;
            if (item != null) out.put(k + ".item", ForgeRegistries.ITEMS.getKey(item.getItem()) + " " + item.getCount());
            out.put(k + ".visible", String.valueOf(e.visible()));
            out.put(k + ".enabled", String.valueOf(e.enabled()));
            // 0.1.152: where a face comes from and whether it is there ("list", "textures ready", "account loading")
            if (e.type.equals("head")) out.put("head." + e.id, ScreenHeads.describe(who(o)));
        }
        for (Map.Entry<String, Object> v : values.getOrDefault(screen.id, Map.of()).entrySet()) out.put("element." + v.getKey() + ".value", String.valueOf(v.getValue()));
        StringBuilder cut = new StringBuilder();
        int checked = 0;
        for (Map.Entry<String, AbstractWidget> w : widgets.entrySet()) {
            AbstractWidget widget = w.getValue();
            Rect c = clipOf.get(widget);
            boolean seen = widget.visible && (c == null || c.contains(widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0));
            out.put("widget." + w.getKey(), widget.getX() + " " + widget.getY() + " " + widget.getWidth() + " " + widget.getHeight() + (seen ? "" : " hidden"));
            // whether its label is drawn whole (0.1.132): the label's width against the room the widget gives it
            Component label = ScreenWidgets.labelOf(widget);
            if (!seen || label == null || label.getString().isEmpty()) continue;
            checked++;
            int need = font.width(label), room = ScreenWidgets.labelRoom(widget);
            out.put("label." + w.getKey(), need + "/" + room);
            if (need > room) cut.append(cut.length() == 0 ? "" : "; ").append(w.getKey()).append(" \"").append(label.getString()).append("\" ").append(need).append(">").append(room);
        }
        out.put("labels.checked", String.valueOf(checked));
        out.put("labels.cut", cut.toString());
        // the close controls (0.1.133): the header's × and the footer's own Close; one of them where Escape closes
        out.put("close.header", String.valueOf(headerClose));
        out.put("close.footer", footerCloseId == null ? "" : footerCloseId);
        out.put("back", String.valueOf(canGoBack()));
        Component to = backTarget();
        if (to != null) out.put("back.to", to.getString());
        out.put("trail", String.join(">", trail));
        if (focusKey != null) out.put("focus", focusKey);
        return out;
    }
}
