package net.camacraft.camafy.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Screens the server defines and opens on a client, without the client ever holding them beforehand (0.1.95).
 * A host (a mod, Game Start, a KubeJS script, {@code /screen}) builds a {@link ScreenDef} and calls {@link #open};
 * the client draws it in the dashboard look and reports what the player does, and the host's {@link ScreenHandler}
 * hears it. The server can change an open screen ({@link #update}), replace it ({@link #open} again) and close it
 * ({@link #close}); it always knows which screen a player has open ({@link #session}).
 *
 * <p><b>Clients without Camafy</b> ({@link #canShow} false: no {@code camafy:screen} channel, or the switch
 * {@code [screens] serverScreens} off) are shown the screen as a chest menu when it holds only texts, buttons, items,
 * heads and layouts ({@link #chestCanShow}): each becomes an item in a slot, a click runs the element's actions on the
 * server. A screen with inputs, sliders or tabs is not opened for them ({@link Shown#NONE}); the host decides what
 * such a player gets instead.
 *
 * <p><b>What a client sends is a client's word.</b> The session keeps the screen's id, a version that changes with
 * every update, the element ids it sent and each input's limits. A report is taken only for the player's own open
 * session, at a version between the session's start and now and no older than the last change to the elements it
 * names, from the screen on display, from an element that is visible, enabled and has a {@code submit}, with values
 * only for that screen's inputs: texts within their length and free of control characters (a line break only where
 * the input has several lines) and the section sign, numbers finite and inside the slider's range, options from the
 * declared list, booleans for toggles. At most {@link #EVENTS_PER_SECOND} a second per player, by the clock.
 * Anything else is dropped whole and counted ({@link #dropped}, {@link #droppedBy}). A {@code command} action is sent
 * by the client as the player's own command, so the server's own permission check decides it; nothing here runs a
 * command with more than the player's own rights (the chest menu's commands run as the player's own source).
 *
 * <p>All methods are for the server thread.
 *
 * @since 0.1.95
 */
public final class ServerScreens {
    /** Reports a player's client may make in a second (a short burst of as many is allowed). */
    public static final double EVENTS_PER_SECOND = 20;
    /** Fields an update may change. */
    public static final Set<String> UPDATABLE = Set.of("text", "label", "title", "lines", "tooltip", "hint", "value", "min",
            "max", "step", "options", "visible", "enabled", "item", "icon", "player", "texture", "color", "style",
            "max_length", "size", "scale", "align", "decimals", "url", "fit");
    /** Fields whose change alters what the element accepts, or whether it may be used. */
    private static final Set<String> LIMITS = Set.of("min", "max", "step", "options", "visible", "enabled", "max_length", "lines");

    public enum Shown {
        /** The player sees the screen. */
        SCREEN,
        /** The player sees it as a chest menu. */
        CHEST,
        /** Nothing was opened: the player has no client for it, or the screen can't be a chest menu. */
        NONE
    }

    private static final Map<UUID, ScreenSession> OPEN = new ConcurrentHashMap<>();
    private static final Map<UUID, Bucket> RATE = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT = new AtomicInteger();
    private static final Map<String, List<ScreenHandler>> LISTENERS = new ConcurrentHashMap<>();
    private static final AtomicLong PASSED = new AtomicLong(), DROPPED = new AtomicLong(), BACKS = new AtomicLong();
    private static final Map<String, AtomicLong> DROPPED_BY = new ConcurrentHashMap<>();

    private ServerScreens() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(IEventBus forge) {
        ScreenNet.init();
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) left(p);
        });
        forge.addListener((ServerStartingEvent e) -> ScreenFiles.reload());
        forge.addListener((ServerStoppedEvent e) -> {
            for (ScreenSession s : new ArrayList<>(OPEN.values())) {
                s.ended = true;
            }
            OPEN.clear();
            RATE.clear();
        });
        ScreenCommand.init(forge);
    }

    // ------------------------------------------------------------------ who sees what

    /** Whether real screens are sent at all ({@code [screens] serverScreens}). */
    public static boolean enabled() {
        return ScreenConfig.serverScreens();
    }

    /** Whether the player's client can show the screen itself (Camafy 0.1.95 or newer, and the switch on). */
    public static boolean canShow(@Nullable ServerPlayer player) {
        return enabled() && real(player) && ScreenNet.NET.hasChannel(player);
    }

    /** Whether a client without Camafy can be shown this screen as a chest menu. */
    public static boolean chestCanShow(ScreenDef def) {
        return ScreenChest.fits(def);
    }

    private static boolean real(@Nullable ServerPlayer p) {
        return p != null && !(p instanceof FakePlayer) && p.connection != null && !p.hasDisconnected();
    }

    // ------------------------------------------------------------------ opening

    /** Opens the screen for the player, as a chest menu where their client can't show it; see {@link #open(ServerPlayer, ScreenDef, ScreenHandler, boolean)}. */
    public static Shown open(ServerPlayer player, ScreenDef def, @Nullable ScreenHandler handler) {
        return open(player, def, handler, true);
    }

    /**
     * Opens the screen for the player. A screen the player has open already is replaced (its handler hears a
     * {@link ScreenEvent.CloseReason#REPLACED} close); one of the same id keeps its scroll and focus on the client,
     * so a host can redraw a screen by opening it again. The definition is copied: changing it afterwards changes
     * nothing that is open.
     *
     * <p><b>The way back</b> (0.1.132). A screen of another id opened while one is open on the player's client (a
     * click on it opened the next, or the server put one over it) is opened from it: it remembers that screen as the
     * player left it (its updates, the carried screen on display, what the player had typed and set, its handler), and
     * the client draws a Back button that opens it again ({@link ScreenEvent.CloseReason#BACK} for the one left,
     * {@link ScreenEvent.Kind#BACK} for the one that comes back, in a new session). A screen opened again that lies
     * behind takes the way back it had (never a loop); a redraw (the same id) keeps the way back; at most
     * {@link #MAX_BACK} screens are remembered. A screen whose definition says {@code "back": false} has no Back and
     * remembers nothing. Carried screens reached by {@code open} go back the same way, on the client.
     *
     * @param chest whether a client without the channel gets the chest menu (when the screen fits in one)
     */
    public static Shown open(ServerPlayer player, ScreenDef def, @Nullable ScreenHandler handler, boolean chest) {
        if (!real(player) || def == null) return Shown.NONE;
        boolean screen = canShow(player);
        if (!screen && !(chest && chestCanShow(def))) return Shown.NONE;
        ScreenDef own = def.copy();
        ScreenSession old = OPEN.get(player.getUUID());
        ScreenSession s = new ScreenSession(player.getUUID(), NEXT.incrementAndGet(), own, handler);
        if (screen && old != null && !old.ended && !old.chest) follow(s, old);
        OPEN.put(player.getUUID(), s);
        if (old != null && !old.ended) {
            // the old one goes without a word to the client: what comes next takes its place there
            if (old.chest && player.containerMenu == old.menu) {
                old.ended = true;
                player.closeContainer();
            }
            if (!old.chest && !screen && ScreenNet.NET.hasChannel(player)) ScreenNet.NET.toPlayer(player, new ScreenNet.Close(old.id));
            finish(player, old, ScreenEvent.CloseReason.REPLACED, false);
        }
        if (screen) {
            ScreenNet.NET.toPlayer(player, new ScreenNet.Open(s.id, s.version, sent(s)));
            return Shown.SCREEN;
        }
        s.chest = true;
        if (!ScreenChest.open(player, s)) {
            OPEN.remove(player.getUUID(), s);
            s.ended = true;
            return Shown.NONE;
        }
        return Shown.CHEST;
    }

    /** Opens a screen of {@code config/camafy/screens/} by its id. */
    public static Shown openFile(ServerPlayer player, String id, @Nullable ScreenHandler handler) {
        ScreenDef def = ScreenFiles.get(id);
        if (def == null) {
            LogOnce.warn(Camafy.LOGGER, "camafy:screen/nofile/" + id, "[Camafy] no screen \"{}\" in config/camafy/screens/ (/screen reload reads the folder again)", id);
            return Shown.NONE;
        }
        return open(player, def, handler);
    }

    public static Shown openFile(ServerPlayer player, String id) {
        return openFile(player, id, null);
    }

    /**
     * Opens a screen from its JSON (for KubeJS: {@code ServerScreens.openJson(player, JSON.stringify({...}), e => ...)}).
     *
     * @throws IllegalArgumentException with every problem, when the JSON is no screen
     */
    public static Shown openJson(ServerPlayer player, String json, @Nullable ScreenHandler handler) {
        try {
            return open(player, ScreenDef.parse(json), handler);
        } catch (ScreenDef.Invalid e) {
            throw new IllegalArgumentException("not a screen: " + e.getMessage());
        }
    }

    public static Shown openJson(ServerPlayer player, String json) {
        return openJson(player, json, null);
    }

    // ------------------------------------------------------------------ the way back (0.1.132)

    /** Screens a Back can return through, the latest first: older ones are forgotten. */
    public static final int MAX_BACK = 8;

    /** What a new session takes from the one open before it: the way back, and on a redraw the carried screen on display. */
    private static void follow(ScreenSession s, ScreenSession old) {
        if (s.def.id().equals(old.def.id())) {
            // the host draws its screen again: the way back stays, and so does the carried screen the client keeps showing
            s.parent = old.parent;
            if (!old.current.equals(s.def.id()) && s.def.screen(old.current) != null) {
                s.current = old.current;
                for (String t : old.trail) if (s.def.screen(t) != null) s.trail.addLast(t);
            }
            return;
        }
        if (!ScreenDef.backAllowed(s.def.root())) return;
        ScreenSession.Return from = snapshot(old);
        // a screen that lies behind, opened again: it goes back where it went before (Back never runs in a circle)
        for (ScreenSession.Return r = from; r != null; r = r.parent) {
            if (r.def.id().equals(s.def.id())) {
                s.parent = r.parent;
                return;
            }
        }
        s.parent = trim(from, MAX_BACK);
    }

    @Nullable
    private static ScreenSession.Return trim(@Nullable ScreenSession.Return r, int keep) {
        if (r == null || keep <= 0) return null;
        int depth = 0;
        for (ScreenSession.Return x = r; x != null; x = x.parent) depth++;
        if (depth <= keep) return r;
        return new ScreenSession.Return(r.def, r.handler, r.current, r.trail, trim(r.parent, keep - 1));
    }

    /** The session as the player leaves it: a copy of its definition with every input's value as the player had it. */
    private static ScreenSession.Return snapshot(ScreenSession old) {
        ScreenDef copy = old.def.copy();
        for (ScreenDef.Screen sc : copy.screens()) {
            Map<String, Object> held = old.values.get(sc.id);
            if (held == null) continue;
            for (ScreenDef.Element in : sc.inputs()) {
                Object v = held.get(in.id);
                if (v != null) in.json.add("value", json(v));
            }
        }
        copy.changed();
        return new ScreenSession.Return(copy, old.handler, old.current, new ArrayList<>(old.trail), old.parent);
    }

    /** The definition as it is sent for a session: with what the client needs to know of the way back ({@link ScreenDef#BACK_KEY}). */
    private static byte[] sent(ScreenSession s) {
        JsonObject root = s.def.json();
        JsonObject back = new JsonObject();
        back.addProperty("ok", true);
        if (s.parent != null) {
            ScreenDef.Screen was = s.parent.def.screen(s.parent.current);
            if (was == null) was = s.parent.def.root();
            if (was.json.has("title")) back.add("to", was.json.get("title"));
            else back.addProperty("to", s.parent.def.id());
        }
        if (!s.current.equals(s.def.id())) back.addProperty("at", s.current);
        if (!s.trail.isEmpty()) {
            JsonArray t = new JsonArray();
            for (String id : s.trail) t.add(id);
            back.add("trail", t);
        }
        if (s.cameBack) back.addProperty("return", true);
        root.add(ScreenDef.BACK_KEY, back);
        byte[] out = root.toString().getBytes(StandardCharsets.UTF_8);
        return out.length <= ScreenDef.MAX_BYTES ? out : s.def.bytes();
    }

    /**
     * The player pressed Back: to the carried screen before the one on display, or, with none, the screen this
     * session was opened from, opened again as the player left it (a new session; its handler hears
     * {@link ScreenEvent.Kind#BACK}, this one's a {@link ScreenEvent.CloseReason#BACK} close).
     */
    static void back(ServerPlayer player, ScreenNet.Back m) {
        ScreenSession s = sessionOf(player, m.session(), m.version());
        if (s == null) return;
        if (!s.current.equals(m.screen())) {
            drop(player, "back", "\"" + m.screen() + "\" is not on display");
            return;
        }
        if (!s.canGoBack()) {
            drop(player, "back", "there is no way back from \"" + s.current + "\"");
            return;
        }
        if (!s.trail.isEmpty()) {
            String to = s.trail.pollLast();
            if (s.def.screen(to) == null) {
                drop(player, "back", "\"" + to + "\" is gone");
                return;
            }
            PASSED.incrementAndGet();
            s.current = to;
            dispatch(s, new ScreenEvent(ScreenEvent.Kind.NAVIGATE, player, s, s.current, "", s.values(), false, false, null));
            return;
        }
        ScreenSession.Return r = s.parent;
        PASSED.incrementAndGet();
        ScreenSession again = new ScreenSession(player.getUUID(), NEXT.incrementAndGet(), r.def, r.handler);
        if (r.def.screen(r.current) != null) again.current = r.current;
        for (String t : r.trail) if (r.def.screen(t) != null) again.trail.addLast(t);
        again.parent = r.parent;
        again.cameBack = true;
        BACKS.incrementAndGet();
        OPEN.put(player.getUUID(), again);
        finish(player, s, ScreenEvent.CloseReason.BACK, false);
        ScreenNet.NET.toPlayer(player, new ScreenNet.Open(again.id, again.version, sent(again)));
        dispatch(again, new ScreenEvent(ScreenEvent.Kind.BACK, player, again, again.current, "", again.values(), false, false, null));
    }

    /** Screens opened again by Back since the server started (0.1.132). */
    public static long backs() {
        return BACKS.get();
    }

    // ------------------------------------------------------------------ the server changes it

    /** The player's open screen, or null. */
    @Nullable
    public static ScreenSession session(@Nullable ServerPlayer player) {
        if (player == null) return null;
        ScreenSession s = OPEN.get(player.getUUID());
        return s == null || s.ended ? null : s;
    }

    /** Whether the player has a screen of this id open (the opened one's id, or the carried one on display). */
    public static boolean isOpen(@Nullable ServerPlayer player, String screenId) {
        ScreenSession s = session(player);
        return s != null && (s.def.id().equals(screenId) || s.current.equals(screenId));
    }

    /** Changes fields of one element of the screen on display: {@code update(player, "gold", {"value": 40})}. */
    public static boolean update(ServerPlayer player, String element, JsonObject fields) {
        JsonObject change = fields.deepCopy();
        change.addProperty("id", element);
        JsonArray changes = new JsonArray();
        changes.add(change);
        return update(player, changes);
    }

    /**
     * Changes one field of one element (for KubeJS): the value may be a text, a number, a boolean, a
     * {@link Component} or any JSON. An empty element id changes the screen's {@code title} or {@code subtitle}.
     */
    public static boolean update(ServerPlayer player, String element, String field, Object value) {
        JsonObject change = new JsonObject();
        change.addProperty("id", element);
        change.add(field, json(value));
        JsonArray changes = new JsonArray();
        changes.add(change);
        return update(player, changes);
    }

    static JsonElement json(@Nullable Object value) {
        if (value == null) return new JsonPrimitive("");
        if (value instanceof JsonElement j) return j;
        if (value instanceof Component c) return Component.Serializer.toJsonTree(c);
        if (value instanceof Boolean b) return new JsonPrimitive(b);
        if (value instanceof Number n) return new JsonPrimitive(n);
        return new JsonPrimitive(String.valueOf(value));
    }

    /**
     * Changes the open screen: a list of {@code {"id": <element>, <field>: <value>, ...}} ({@link #UPDATABLE} fields;
     * {@code "screen"} names a carried screen instead of the one on display; no {@code id} changes the screen's
     * {@code title} and {@code subtitle}). The whole list is checked as a definition would be and applied, or refused
     * (false, and the problem logged once). The version moves on; a changed limit ({@code min}, {@code max},
     * {@code options}, {@code max_length}, {@code visible}, {@code enabled}, ...) makes reports made before it stale.
     */
    public static boolean update(ServerPlayer player, JsonArray changes) {
        ScreenSession s = session(player);
        if (s == null || changes == null || changes.isEmpty()) return false;
        List<Runnable> apply = new ArrayList<>();
        JsonArray sent = new JsonArray();
        int next = s.version + 1;
        try {
            for (JsonElement ce : changes) {
                if (!ce.isJsonObject()) throw new ScreenDef.Invalid(List.of("a change is not an object"));
                JsonObject c = ce.getAsJsonObject();
                String screenId = ScreenDef.str(c, "screen", s.current);
                ScreenDef.Screen sc = s.def.screen(screenId);
                if (sc == null) throw new ScreenDef.Invalid(List.of("no screen \"" + screenId + "\" in the session"));
                String id = ScreenDef.str(c, "id", "");
                JsonObject out = new JsonObject();
                out.addProperty("screen", screenId);
                if (id.isEmpty()) {
                    for (String key : new String[] {"title", "subtitle"}) {
                        if (!c.has(key)) continue;
                        // a screen whose texts are markup takes a new title as markup too (0.1.139)
                        JsonElement value = ScreenDef.markdown(sc.json) ? ScreenDef.markup(c.get(key)) : c.get(key);
                        ScreenDef.checkComponent(value, "the screen's " + key);
                        out.add(key, value);
                    }
                    apply.add(() -> {
                        for (String key : new String[] {"title", "subtitle"}) if (out.has(key)) sc.json.add(key, out.get(key));
                    });
                    sent.add(out);
                    continue;
                }
                ScreenDef.Element el = sc.element(id);
                if (el == null) throw new ScreenDef.Invalid(List.of("no element \"" + id + "\" in screen \"" + screenId + "\""));
                JsonObject merged = el.json.deepCopy();
                List<String> keys = new ArrayList<>();
                for (Map.Entry<String, JsonElement> f : c.entrySet()) {
                    String key = f.getKey();
                    if (key.equals("id") || key.equals("screen")) continue;
                    if (!UPDATABLE.contains(key)) throw new ScreenDef.Invalid(List.of("\"" + key + "\" of an element can't be updated (replace the screen instead)"));
                    merged.add(key, f.getValue());
                    keys.add(key);
                }
                JsonObject checked = ScreenDef.checkElement(el, merged);
                out.addProperty("id", id);
                for (String key : keys) if (checked.has(key)) out.add(key, checked.get(key));
                boolean limits = keys.stream().anyMatch(LIMITS::contains);
                apply.add(() -> {
                    for (Map.Entry<String, JsonElement> f : out.entrySet()) {
                        if (!f.getKey().equals("id") && !f.getKey().equals("screen")) el.json.add(f.getKey(), f.getValue());
                    }
                    if (limits) s.changedAt.put(ScreenSession.key(screenId, id), next);
                    if (el.isInput()) {
                        Map<String, Object> held = s.values.computeIfAbsent(screenId, k -> new LinkedHashMap<>());
                        if (out.has("value")) {
                            held.put(id, ScreenSession.initial(el));
                        } else if (limits) {
                            // the value the player set stays where the new limits allow it (the client does the same)
                            Object kept = check(el, held.get(id));
                            held.put(id, kept != null ? kept : ScreenSession.initial(el));
                        }
                    }
                });
                sent.add(out);
            }
        } catch (ScreenDef.Invalid e) {
            LogOnce.warn(Camafy.LOGGER, "camafy:screen/update/" + s.def.id() + "/" + e.getMessage(), "[Camafy] an update of screen \"{}\" was refused: {}", s.def.id(), e.getMessage());
            return false;
        }
        byte[] bytes = sent.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > ScreenNet.MAX_UPDATE_BYTES) {
            LogOnce.warn(Camafy.LOGGER, "camafy:screen/updatesize/" + s.def.id(), "[Camafy] an update of screen \"{}\" is {} bytes, over {}: replace the screen instead", s.def.id(), bytes.length, ScreenNet.MAX_UPDATE_BYTES);
            return false;
        }
        for (Runnable r : apply) r.run();
        s.version = next;
        if (s.chest) ScreenChest.refresh(player, s);
        else ScreenNet.NET.toPlayer(player, new ScreenNet.Update(s.id, s.version, bytes));
        return true;
    }

    /** Closes the player's screen (their handler hears a {@link ScreenEvent.CloseReason#SERVER} close). */
    public static boolean close(ServerPlayer player) {
        ScreenSession s = session(player);
        if (s == null) return false;
        if (s.chest) {
            s.ended = true;
            if (player.containerMenu == s.menu) player.closeContainer();
        } else if (ScreenNet.NET.hasChannel(player)) {
            ScreenNet.NET.toPlayer(player, new ScreenNet.Close(s.id));
        }
        finish(player, s, ScreenEvent.CloseReason.SERVER, true);
        return true;
    }

    /** Closes the player's screen only when it is this one (a host's own, not another host's that took its place). */
    public static boolean close(ServerPlayer player, ScreenSession session) {
        return session(player) == session && close(player);
    }

    // ------------------------------------------------------------------ listeners

    /** Hears every event of every screen of this id (the opened definition's id), whoever opened it. */
    public static void listen(String screenId, ScreenHandler handler) {
        LISTENERS.computeIfAbsent(screenId, k -> new CopyOnWriteArrayList<>()).add(handler);
    }

    public static void unlisten(String screenId, ScreenHandler handler) {
        List<ScreenHandler> list = LISTENERS.get(screenId);
        if (list != null) list.remove(handler);
    }

    // ------------------------------------------------------------------ counts

    /** Reports from clients passed on since the server started. */
    public static long passed() {
        return PASSED.get();
    }

    /** Reports dropped since the server started. */
    public static long dropped() {
        return DROPPED.get();
    }

    /** Dropped reports by why: {@code rate}, {@code session}, {@code version}, {@code screen}, {@code element}, {@code value}, {@code navigate}, {@code back}. */
    public static Map<String, Long> droppedBy() {
        Map<String, Long> out = new TreeMap<>();
        for (Map.Entry<String, AtomicLong> e : DROPPED_BY.entrySet()) out.put(e.getKey(), e.getValue().get());
        return out;
    }

    /** Players with a screen open: name, the screen's id, chest or screen. */
    public static Map<String, String> openScreens(net.minecraft.server.MinecraftServer server) {
        Map<String, String> out = new TreeMap<>();
        for (ScreenSession s : OPEN.values()) {
            ServerPlayer p = server.getPlayerList().getPlayer(s.player);
            if (p != null && !s.ended) out.put(p.getGameProfile().getName(), s.def.id() + (s.current.equals(s.def.id()) ? "" : "/" + s.current) + (s.chest ? " (chest)" : ""));
        }
        return out;
    }

    private static void drop(ServerPlayer player, String why, String detail) {
        DROPPED.incrementAndGet();
        DROPPED_BY.computeIfAbsent(why, k -> new AtomicLong()).incrementAndGet();
        LogOnce.warn(Camafy.LOGGER, "camafy:screen/drop/" + why + "/" + player.getUUID(),
                "[Camafy] dropped a screen report from {} ({}: {}; logged once a player and reason)", player.getGameProfile().getName(), why, detail);
    }

    // ------------------------------------------------------------------ from a client

    private static boolean rate(ServerPlayer player) {
        return RATE.computeIfAbsent(player.getUUID(), id -> new Bucket(EVENTS_PER_SECOND)).take();
    }

    /** The session a report names, or null (and the report dropped). */
    @Nullable
    private static ScreenSession sessionOf(ServerPlayer player, int session, int version) {
        if (!rate(player)) {
            drop(player, "rate", "over " + (int) EVENTS_PER_SECOND + " a second");
            return null;
        }
        ScreenSession s = OPEN.get(player.getUUID());
        if (s == null || s.ended || s.chest || s.id != session) {
            drop(player, "session", "session " + session + " is not the open one");
            return null;
        }
        if (version < 1 || version > s.version) {
            drop(player, "version", "version " + version + " of " + s.version);
            return null;
        }
        return s;
    }

    static void received(ServerPlayer player, ScreenNet.Event m) {
        ScreenSession s = sessionOf(player, m.session(), m.version());
        if (s == null) return;
        if (!s.current.equals(m.screen())) {
            drop(player, "screen", "\"" + m.screen() + "\" is not on display");
            return;
        }
        ScreenDef.Screen screen = s.def.screen(s.current);
        ScreenDef.Element source = screen == null ? null : screen.element(m.element());
        boolean change = m.kind() == ScreenNet.KIND_CHANGE;
        if (source == null || !source.usable() || !source.sends(change) || (change && !source.isInput()) || (m.kind() != ScreenNet.KIND_SUBMIT && !change)) {
            drop(player, "element", "\"" + m.element() + "\" can't send that");
            return;
        }
        if (m.version() < s.changedAt(s.current, source.id)) {
            drop(player, "version", "element \"" + source.id + "\" changed after version " + m.version());
            return;
        }
        // which inputs may come along
        Set<String> allowed = new java.util.HashSet<>();
        if (change) {
            allowed.add(source.id);
        } else {
            JsonArray named = null;
            for (JsonElement a : source.actions()) {
                if (a.isJsonObject() && "submit".equals(ScreenDef.str(a.getAsJsonObject(), "type", "")) && a.getAsJsonObject().has("values")) {
                    named = a.getAsJsonObject().getAsJsonArray("values");
                }
            }
            if (named != null) {
                for (JsonElement n : named) allowed.add(n.getAsString());
            } else {
                for (ScreenDef.Element in : screen.inputs()) allowed.add(in.id);
            }
        }
        Map<String, Object> accepted = new HashMap<>();
        for (Map.Entry<String, Object> v : m.values().entrySet()) {
            ScreenDef.Element in = screen.element(v.getKey());
            if (in == null || !in.isInput() || !allowed.contains(in.id) || !in.usable()) {
                drop(player, "value", "\"" + v.getKey() + "\" is no input it may send");
                return;
            }
            if (m.version() < s.changedAt(s.current, in.id)) {
                drop(player, "version", "input \"" + in.id + "\" changed after version " + m.version());
                return;
            }
            Object ok = check(in, v.getValue());
            if (ok == null) {
                drop(player, "value", "\"" + v.getKey() + "\" is outside what it takes");
                return;
            }
            accepted.put(in.id, ok);
        }
        if (change && !accepted.containsKey(source.id)) {
            drop(player, "value", "a change of \"" + source.id + "\" without its value");
            return;
        }
        Map<String, Object> held = s.values.computeIfAbsent(s.current, k -> new LinkedHashMap<>());
        held.putAll(accepted);
        PASSED.incrementAndGet();
        boolean right = (m.flags() & ScreenNet.FLAG_RIGHT) != 0, shift = (m.flags() & ScreenNet.FLAG_SHIFT) != 0;
        dispatch(s, new ScreenEvent(change ? ScreenEvent.Kind.CHANGE : ScreenEvent.Kind.SUBMIT, player, s, s.current, source.id,
                new ScreenValues(held), right, shift, null));
    }

    /**
     * A value a client sent for an input, as the input takes it, or null when it is outside: a text within its
     * length, without control characters (a line break only in an input of several lines) or the section sign; a
     * boolean for a toggle; one of a choice's option ids; a finite number in a slider's range, held to its step.
     */
    @Nullable
    public static Object check(ScreenDef.Element input, @Nullable Object raw) {
        if (raw == null) return null;
        switch (input.type) {
            case "input" -> {
                if (!(raw instanceof String text) || text.length() > input.maxLength()) return null;
                if (input.numeric()) {
                    // a whole number: anything else a client sends is read as the digits in it, within the bounds
                    String digits = text.replaceAll("[^0-9]", "");
                    if (digits.isEmpty()) return "";
                    if (digits.length() > 18) digits = digits.substring(0, 18);
                    long v = Long.parseLong(digits);
                    if (input.json().has("min")) v = Math.max(v, (long) input.min());
                    if (input.json().has("max")) v = Math.min(v, (long) input.max());
                    return Long.toString(v);
                }
                boolean lines = input.lines() > 1;
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c == '\n' && lines) continue;
                    if (!SharedConstants.isAllowedChatCharacter(c)) return null;
                }
                return text;
            }
            case "toggle" -> {
                return raw instanceof Boolean b ? b : null;
            }
            case "choice" -> {
                return raw instanceof String id && input.options().contains(id) ? id : null;
            }
            case "slider" -> {
                if (!(raw instanceof Number n)) return null;
                double v = n.doubleValue();
                if (!Double.isFinite(v)) return null;
                double min = input.min(), max = input.max(), eps = (max - min) * 1e-9;
                if (v < min - eps || v > max + eps) return null;
                return ScreenDef.snap(v, min, max, input.step());
            }
            default -> {
                return null;
            }
        }
    }

    static void navigated(ServerPlayer player, ScreenNet.Navigate m) {
        ScreenSession s = sessionOf(player, m.session(), m.version());
        if (s == null) return;
        ScreenDef.Screen from = s.def.screen(s.current);
        if (s.def.screen(m.screen()) == null || from == null || !opens(from, m.screen())) {
            drop(player, "navigate", "\"" + m.screen() + "\" is not reachable from \"" + s.current + "\"");
            return;
        }
        PASSED.incrementAndGet();
        // the way back through carried screens (0.1.132; the client keeps the same): a screen's own button back to
        // one it came through goes back to it, anything else is one step further
        if (s.trail.contains(m.screen())) {
            while (!s.trail.isEmpty() && !s.trail.pollLast().equals(m.screen())) {
                // dropped down to it
            }
        } else {
            s.trail.addLast(s.current);
            while (s.trail.size() > ScreenDef.MAX_SCREENS) s.trail.pollFirst();
        }
        s.current = m.screen();
        dispatch(s, new ScreenEvent(ScreenEvent.Kind.NAVIGATE, player, s, s.current, "", s.values(), false, false, null));
    }

    /** Whether an element of the screen that may be used has an {@code open} of that screen. */
    static boolean opens(ScreenDef.Screen from, String target) {
        for (ScreenDef.Element e : from.elements.values()) {
            if (!e.usable()) continue;
            for (JsonElement a : e.actions()) {
                if (a.isJsonObject() && "open".equals(ScreenDef.str(a.getAsJsonObject(), "type", "")) && target.equals(ScreenDef.str(a.getAsJsonObject(), "screen", ""))) return true;
            }
        }
        return false;
    }

    static void closedByClient(ServerPlayer player, int session) {
        ScreenSession s = OPEN.get(player.getUUID());
        if (s == null || s.ended || s.chest || s.id != session) return;   // an old session's close: nothing to do
        finish(player, s, ScreenEvent.CloseReason.PLAYER, true);
    }

    /** The chest menu of a session was closed (by the player, or by something else of the server). */
    static void closedChest(ServerPlayer player, ScreenSession s) {
        if (s.ended || s.switching || OPEN.get(player.getUUID()) != s) return;
        finish(player, s, ScreenEvent.CloseReason.PLAYER, true);
    }

    /** A click in a chest menu that the session's actions answered with a submit. */
    static void chestSubmit(ServerPlayer player, ScreenSession s, String element, boolean right, boolean shift) {
        if (!rate(player)) {
            drop(player, "rate", "over " + (int) EVENTS_PER_SECOND + " a second");
            return;
        }
        PASSED.incrementAndGet();
        dispatch(s, new ScreenEvent(ScreenEvent.Kind.SUBMIT, player, s, s.current, element, s.values(), right, shift, null));
    }

    static void chestNavigated(ServerPlayer player, ScreenSession s) {
        dispatch(s, new ScreenEvent(ScreenEvent.Kind.NAVIGATE, player, s, s.current, "", s.values(), false, false, null));
    }

    private static void left(ServerPlayer player) {
        RATE.remove(player.getUUID());
        ScreenSession s = OPEN.remove(player.getUUID());
        if (s != null && !s.ended) finish(player, s, ScreenEvent.CloseReason.LEFT, false);
    }

    /** Ends a session and tells its handler, once. */
    private static void finish(ServerPlayer player, ScreenSession s, ScreenEvent.CloseReason reason, boolean remove) {
        if (remove) OPEN.remove(player.getUUID(), s);
        s.ended = true;
        if (s.closeTold) return;
        s.closeTold = true;
        dispatch(s, new ScreenEvent(ScreenEvent.Kind.CLOSE, player, s, s.current, "", s.values(), false, false, reason));
    }

    private static void dispatch(ScreenSession s, ScreenEvent event) {
        if (s.handler != null) guarded(s, "handler", () -> s.handler.handle(event));
        List<ScreenHandler> listeners = LISTENERS.get(s.def.id());
        if (listeners != null) for (ScreenHandler h : listeners) guarded(s, "listener", () -> h.handle(event));
        guarded(s, "event", () -> MinecraftForge.EVENT_BUS.post(new ServerScreenEvent(event)));
    }

    private static void guarded(ScreenSession s, String what, Runnable call) {
        try {
            call.run();
        } catch (RuntimeException | LinkageError e) {
            LogOnce.error(Camafy.LOGGER, "camafy:screen/" + what + "/" + s.def.id(), "[Camafy] a {} of screen \"{}\" failed (logged once)", what, s.def.id(), e);
        }
    }

    /** What one player may send, counted by the clock. */
    private static final class Bucket {
        private final double perSecond;
        private double tokens;
        private long last = System.nanoTime();

        Bucket(double perSecond) {
            this.perSecond = perSecond;
            this.tokens = perSecond;
        }

        synchronized boolean take() {
            long now = System.nanoTime();
            tokens = Math.min(perSecond, tokens + (now - last) / 1.0e9 * perSecond);
            last = now;
            if (tokens < 1) return false;
            tokens -= 1;
            return true;
        }
    }
}
