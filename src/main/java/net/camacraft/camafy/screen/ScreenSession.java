package net.camacraft.camafy.screen;

import com.google.gson.JsonObject;
import net.minecraft.world.inventory.AbstractContainerMenu;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A screen the server has open for a player, as the server keeps it: which definition, which of its screens is on
 * display, a version that changes with every update, when each element last changed what it accepts, and the
 * values of the inputs as far as the server has accepted them. A client's report is judged against this, never
 * against what the client says it has. One per player at a time; a new {@link ServerScreens#open} starts a new one.
 *
 * @since 0.1.95
 */
public final class ScreenSession {
    final UUID player;
    final int id;
    final ScreenDef def;
    @Nullable
    final ScreenHandler handler;
    String current;
    int version = 1;
    /** Per screen, per element: the version at which what it accepts (or whether it may be used) last changed. */
    final Map<String, Integer> changedAt = new HashMap<>();
    /** Per screen: the inputs' values. */
    final Map<String, Map<String, Object>> values = new HashMap<>();
    boolean ended;
    /** Its handler has heard the close. */
    boolean closeTold;

    /** The chest menu standing in for the screen, for a client without Camafy's channel. */
    boolean chest;
    @Nullable
    AbstractContainerMenu menu;
    final Map<Integer, String> slots = new HashMap<>();
    /** The chest is being reopened for another carried screen: its close is not the session's. */
    boolean switching;

    /** The screen this one was opened from, as the player left it (0.1.132): where Back goes once {@link #trail} is empty. */
    @Nullable
    Return parent;
    /** The carried screens the player went through to reach the one on display, the latest last (Back goes to it). */
    final Deque<String> trail = new ArrayDeque<>();
    /** Opened again by Back (0.1.132). */
    boolean cameBack;

    ScreenSession(UUID player, int id, ScreenDef def, @Nullable ScreenHandler handler) {
        this.player = player;
        this.id = id;
        this.def = def;
        this.handler = handler;
        this.current = def.id();
        for (ScreenDef.Screen s : def.screens()) {
            Map<String, Object> v = new LinkedHashMap<>();
            for (ScreenDef.Element e : s.inputs()) v.put(e.id, initial(e));
            values.put(s.id, v);
        }
    }

    static Object initial(ScreenDef.Element e) {
        JsonObject o = e.json;
        return switch (e.type) {
            case "toggle" -> ScreenDef.bool(o, "value", false);
            case "slider" -> ScreenDef.num(o, "value", e.min());
            default -> ScreenDef.str(o, "value", "");
        };
    }

    static String key(String screen, String element) {
        return screen + '\u0000' + element;
    }

    int changedAt(String screen, String element) {
        return changedAt.getOrDefault(key(screen, element), 0);
    }

    // ---------------------------------------------------------------- reading

    public UUID player() {
        return player;
    }

    /** The session's number (a server-wide count). */
    public int id() {
        return id;
    }

    /** The id of the screen on display (the root's, or a carried screen's). */
    public String screenId() {
        return current;
    }

    /** The id of the definition that was opened. */
    public String rootId() {
        return def.id();
    }

    public int version() {
        return version;
    }

    /** Whether the player sees it as a chest menu (no Camafy channel on their client). */
    public boolean isChest() {
        return chest;
    }

    public boolean isOpen() {
        return !ended;
    }

    /** The definition, with every update applied so far (live: do not change it, go through {@link ServerScreens#update}). */
    public ScreenDef definition() {
        return def;
    }

    /** The inputs of the screen on display, as the server holds them. */
    public ScreenValues values() {
        return values(current);
    }

    public ScreenValues values(String screen) {
        Map<String, Object> v = values.get(screen);
        return v == null ? ScreenValues.EMPTY : new ScreenValues(v);
    }

    /** Whether the player can go Back from the screen on display: to a carried screen before it, or to the screen this one was opened from (0.1.132). */
    public boolean canGoBack() {
        return !chest && ScreenDef.backAllowed(def.screen(current)) && (!trail.isEmpty() || parent != null);
    }

    /** The id of the screen this one was opened from (the one Back reopens), or null (0.1.132). */
    @Nullable
    public String parentId() {
        return parent == null ? null : parent.def.id();
    }

    /** How many screens lie behind this one, the ones it was opened from (0.1.132). */
    public int depth() {
        int n = 0;
        for (Return r = parent; r != null; r = r.parent) n++;
        return n;
    }

    /** Whether this session was opened again by the player's Back (0.1.132; its handler heard {@link ScreenEvent.Kind#BACK}). */
    public boolean cameBack() {
        return cameBack;
    }

    /** The carried screens behind the one on display, the oldest first (0.1.132). */
    public List<String> trail() {
        return new ArrayList<>(trail);
    }

    /**
     * A screen as the player left it for one opened from it (0.1.132): its definition with every update and the
     * player's values written in, the carried screen on display and the way there, its handler, and the screen it was
     * opened from in turn. Back opens it again as a new session.
     */
    static final class Return {
        final ScreenDef def;
        @Nullable
        final ScreenHandler handler;
        final String current;
        final List<String> trail;
        @Nullable
        final Return parent;

        Return(ScreenDef def, @Nullable ScreenHandler handler, String current, List<String> trail, @Nullable Return parent) {
            this.def = def;
            this.handler = handler;
            this.current = current;
            this.trail = trail;
            this.parent = parent;
        }
    }

    @Override
    public String toString() {
        return "ScreenSession[" + id + " " + def.id() + "/" + current + " v" + version + (chest ? " chest" : "") + (ended ? " ended" : "") + "]";
    }
}
