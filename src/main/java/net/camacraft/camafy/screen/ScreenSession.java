package net.camacraft.camafy.screen;

import com.google.gson.JsonObject;
import net.minecraft.world.inventory.AbstractContainerMenu;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

    @Override
    public String toString() {
        return "ScreenSession[" + id + " " + def.id() + "/" + current + " v" + version + (chest ? " chest" : "") + (ended ? " ended" : "") + "]";
    }
}
