package net.camacraft.camafy.bans;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A group of bans (0.1.141): a name for a set of entries, so the list reads in parts ({@code guns}, {@code staff_tools},
 * {@code placeholders}), commands work on a part at once ({@code /itemban group ...}) and a permission lets a player
 * past one part ({@code camafy.itembans.bypass.<group>}, {@link BanGroupBypass}). An entry belongs to the group its
 * {@code group} names; an entry without one belongs to the group whose {@link #by} lists its author ({@code "by"}),
 * else to a group named after its author, else to {@link #OTHER}, so a file written before groups works as it is.
 * The file may describe a group under {@code "groups"}: a name and an icon for the menu, a reason, and the authors it
 * takes in.
 * <pre>{@code
 * "groups": {
 *   "guns": {"name": "Guns", "icon": "pointblank:ak47", "reason": "bought from the shops, never made", "by": ["gunshop", "guns"]}
 * }
 * }</pre>
 *
 * @param id     the group's id: lower case letters, digits and {@code _} ({@link #sanitize})
 * @param name   what the menu calls it, null for the id
 * @param icon   an item id the menu shows for it, null for none
 * @param reason why its items are banned, null for none
 * @param by     the authors ({@code "by"} of an entry) whose entries without a group of their own belong here
 * @since 0.1.141
 */
public record BanGroup(String id, @Nullable String name, @Nullable String icon, @Nullable String reason, List<String> by) {
    /** The group of entries that name no group and no author. */
    public static final String OTHER = "other";
    /** Not a group's id: {@code camafy.itembans.bypass.all} is every group. */
    public static final String ALL = "all";

    public BanGroup {
        id = sanitize(id);
        if (id == null) throw new IllegalArgumentException("a group needs an id of letters, digits or _");
        name = blankToNull(name);
        icon = blankToNull(icon);
        reason = blankToNull(reason);
        by = by == null ? List.of() : List.copyOf(by);
    }

    /** A group with nothing but its id. */
    public static BanGroup of(String id) {
        return new BanGroup(id, null, null, null, List.of());
    }

    /**
     * A group id from any text: lower case, every character but {@code a-z}, {@code 0-9} and {@code _} made {@code _},
     * runs of them one, none at either end; null when nothing is left. A permission node is built from it, so it holds
     * nothing a node can't.
     */
    public static @Nullable String sanitize(@Nullable String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_").replaceAll("_+", "_");
        s = s.replaceAll("^_+", "").replaceAll("_+$", "");
        return s.isEmpty() ? null : s;
    }

    /** What the menu calls it: its name, else its id with a capital and spaces. */
    public String displayName() {
        if (name != null) return name;
        String s = id.replace('_', ' ');
        return s.isEmpty() ? id : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public BanGroup withName(@Nullable String n) {
        return new BanGroup(id, n, icon, reason, by);
    }

    public BanGroup withIcon(@Nullable String i) {
        return new BanGroup(id, name, i, reason, by);
    }

    public BanGroup withReason(@Nullable String r) {
        return new BanGroup(id, name, icon, r, by);
    }

    public BanGroup withId(String newId) {
        return new BanGroup(newId, name, icon, reason, by);
    }

    /** Whether the group says nothing beyond its id (it need not be written). */
    public boolean bare() {
        return name == null && icon == null && reason == null && by.isEmpty();
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        if (name != null) o.addProperty("name", name);
        if (icon != null) o.addProperty("icon", icon);
        if (reason != null) o.addProperty("reason", reason);
        if (!by.isEmpty()) {
            JsonArray a = new JsonArray();
            for (String b : by) a.add(b);
            o.add("by", a);
        }
        return o;
    }

    /**
     * @throws IllegalArgumentException for an id that holds nothing usable
     */
    public static BanGroup fromJson(String id, JsonElement e) {
        if (e == null || !e.isJsonObject()) return of(id);
        JsonObject o = e.getAsJsonObject();
        List<String> by = new ArrayList<>();
        JsonElement b = o.get("by");
        if (b != null && b.isJsonArray()) {
            for (JsonElement x : b.getAsJsonArray()) if (x.isJsonPrimitive()) by.add(x.getAsString());
        } else if (b != null && b.isJsonPrimitive()) {
            by.add(b.getAsString());
        }
        return new BanGroup(id, str(o, "name"), str(o, "icon"), str(o, "reason"), by);
    }

    private static @Nullable String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? null : e.getAsString();
    }

    private static @Nullable String blankToNull(@Nullable String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
