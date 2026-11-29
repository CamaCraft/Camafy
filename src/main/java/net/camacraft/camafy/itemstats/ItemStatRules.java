package net.camacraft.camafy.itemstats;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.config.IdMatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The item stat rules in force (0.1.134, patch {@code item_stats}): one immutable list, as
 * {@code config/camafy-itemstats.json} holds it, with what it comes to for each item worked out once and kept.
 * <pre>{@code
 * {"network": false,
 *  "rules": [
 *   {"item": "minecraft:diamond_sword", "attack_damage": 9, "attack_speed": "x1.25"},
 *   {"item": "#minecraft:pickaxes", "mining_speed": "x1.5"},
 *   {"item": "moonsweaponry:*_greatsword", "attack_damage": "x0.9", "durability": 900}]}
 * }</pre>
 * {@code item} is an id, a {@code #tag} or a pattern ({@code *} and {@code ?}, or a regular expression between slashes:
 * {@link IdMatcher}). A number sets the value, a text {@code "x1.5"} multiplies the item's own. Where several rules name
 * a stat for one item, a rule by id wins over one by tag, which wins over one by pattern; among equals the later one.
 * A stat no rule names stays the item's own.
 */
public final class ItemStatRules {
    public static final ItemStatRules EMPTY = new ItemStatRules(List.of(), false);

    /** One value: set to it, or the item's own multiplied by it. */
    public record Change(boolean multiply, double value) {
        public double apply(double own) {
            return multiply ? own * value : value;
        }

        public String text() {
            return (multiply ? "x" : "") + number(value);
        }

        JsonElement toJson() {
            if (multiply) return new com.google.gson.JsonPrimitive("x" + number(value));
            return new com.google.gson.JsonPrimitive(value == Math.rint(value) && Math.abs(value) < 1e9 ? (Number) (long) value : (Number) value);
        }
    }

    /** How a rule names its items; the higher wins where two rules name the same stat. */
    public enum Kind { PATTERN, TAG, EXACT }

    /** A rule: its target as written, and the stats it changes. */
    public static final class Rule {
        public final String target;
        public final Kind kind;
        @Nullable
        private final ResourceLocation id;
        @Nullable
        private final IdMatcher<Item> matcher;
        private final EnumMap<ItemStat, Change> changes;

        Rule(String target, Map<ItemStat, Change> changes) {
            this.target = target;
            this.changes = new EnumMap<>(ItemStat.class);
            this.changes.putAll(changes);
            if (target.startsWith("#")) {
                kind = Kind.TAG;
                id = null;
                matcher = IdMatcher.items("item stats", List.of(target));
            } else if (isPattern(target)) {
                kind = Kind.PATTERN;
                id = null;
                matcher = IdMatcher.items("item stats", List.of(target));
            } else {
                kind = Kind.EXACT;
                id = ResourceLocation.tryParse(target);
                matcher = null;
            }
        }

        public Map<ItemStat, Change> changes() {
            return java.util.Collections.unmodifiableMap(changes);
        }

        boolean matches(Item item) {
            if (kind == Kind.EXACT) return id != null && id.equals(BuiltInRegistries.ITEM.getKey(item));
            return matcher != null && matcher.matches(item);
        }

        /** Whether the target reads at all (an id, a tag's name, a pattern that compiles). */
        boolean valid() {
            return kind == Kind.EXACT ? id != null : matcher != null && !matcher.isEmpty();
        }

        public String describe() {
            StringBuilder b = new StringBuilder(target).append(":");
            for (Map.Entry<ItemStat, Change> e : changes.entrySet()) b.append(' ').append(e.getKey().id).append(' ').append(e.getValue().text());
            return b.toString();
        }
    }

    /** What the rules come to for one item: a change per stat, or none. */
    public static final class Resolved {
        static final Resolved NONE = new Resolved();
        private final Change[] byStat = new Change[ItemStat.VALUES.length];
        private final String[] from = new String[ItemStat.VALUES.length];
        private boolean any;
        private boolean anyAttribute;

        @Nullable
        public Change get(ItemStat stat) {
            return byStat[stat.ordinal()];
        }

        /** The rule's target a stat's change comes from, or null. */
        @Nullable
        public String from(ItemStat stat) {
            return from[stat.ordinal()];
        }

        public boolean any() {
            return any;
        }

        public boolean anyAttribute() {
            return anyAttribute;
        }
    }

    private final List<Rule> rules;
    public final boolean network;
    private final boolean[] has = new boolean[ItemStat.VALUES.length];
    private final boolean hasAttributes;
    private final ConcurrentHashMap<Item, Resolved> cache = new ConcurrentHashMap<>();

    private ItemStatRules(List<Rule> rules, boolean network) {
        this.rules = List.copyOf(rules);
        this.network = network;
        boolean attributes = false;
        for (Rule r : this.rules) {
            for (ItemStat s : r.changes.keySet()) {
                has[s.ordinal()] = true;
                if (s.isAttribute()) attributes = true;
            }
        }
        this.hasAttributes = attributes;
    }

    public List<Rule> rules() {
        return rules;
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /** Whether any rule names this stat (the hooks ask this first). */
    public boolean has(ItemStat stat) {
        return has[stat.ordinal()];
    }

    public boolean hasAttributes() {
        return hasAttributes;
    }

    /** Tags changed: what each item comes to is worked out again. */
    public void clearCache() {
        cache.clear();
    }

    /** What the rules come to for the item ({@link Resolved#any()} false when none names it). */
    public Resolved resolve(Item item) {
        if (rules.isEmpty()) return Resolved.NONE;
        Resolved r = cache.get(item);
        if (r != null) return r;
        r = compute(item);
        cache.put(item, r);
        return r;
    }

    private Resolved compute(Item item) {
        Resolved out = null;
        Kind[] rank = null;
        for (Rule rule : rules) {
            if (!rule.matches(item)) continue;
            if (out == null) {
                out = new Resolved();
                rank = new Kind[ItemStat.VALUES.length];
            }
            for (Map.Entry<ItemStat, Change> e : rule.changes.entrySet()) {
                int i = e.getKey().ordinal();
                if (rank[i] != null && rank[i].ordinal() > rule.kind.ordinal()) continue; // a more exact rule already has it
                rank[i] = rule.kind;
                out.byStat[i] = e.getValue();
                out.from[i] = rule.target;
                out.any = true;
                if (e.getKey().isAttribute()) out.anyAttribute = true;
            }
        }
        return out == null || !out.any ? Resolved.NONE : out;
    }

    // ------------------------------------------------------------------ changing (each gives a new list)

    /** The rules with {@code target}'s {@code stat} set to {@code change}. */
    public ItemStatRules with(String target, ItemStat stat, Change change) {
        List<Rule> next = new ArrayList<>();
        boolean found = false;
        for (Rule r : rules) {
            if (r.target.equals(target)) {
                EnumMap<ItemStat, Change> c = new EnumMap<>(r.changes);
                c.put(stat, change);
                next.add(new Rule(target, c));
                found = true;
            } else next.add(r);
        }
        if (!found) next.add(new Rule(target, Map.of(stat, change)));
        return new ItemStatRules(next, network);
    }

    /** The rules without {@code target}'s {@code stat} (null: without the whole rule). */
    public ItemStatRules without(String target, @Nullable ItemStat stat) {
        List<Rule> next = new ArrayList<>();
        for (Rule r : rules) {
            if (!r.target.equals(target)) {
                next.add(r);
                continue;
            }
            if (stat == null) continue;
            EnumMap<ItemStat, Change> c = new EnumMap<>(r.changes);
            c.remove(stat);
            if (!c.isEmpty()) next.add(new Rule(target, c));
        }
        return new ItemStatRules(next, network);
    }

    public ItemStatRules withNetwork(boolean on) {
        return new ItemStatRules(rules, on);
    }

    @Nullable
    public Rule rule(String target) {
        for (Rule r : rules) if (r.target.equals(target)) return r;
        return null;
    }

    // ------------------------------------------------------------------ JSON

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("_comment", "Item stats changed by Camafy's patch item_stats (/itemstats). item: an id, a #tag or a pattern (* and ?). "
                + "A number sets a stat, a text like \"x1.5\" multiplies the item's own. Stats: attack_damage and attack_speed (as the tooltip shows them), "
                + "attack_knockback, armor, armor_toughness, knockback_resistance, durability, mining_speed, mining_level (0 wood to 4 netherite), enchantability. "
                + "network: true shares the rules with every server of the network through the shared storage.");
        o.addProperty("network", network);
        JsonArray list = new JsonArray();
        for (Rule r : rules) {
            JsonObject e = new JsonObject();
            e.addProperty("item", r.target);
            for (Map.Entry<ItemStat, Change> c : r.changes.entrySet()) e.add(c.getKey().id, c.getValue().toJson());
            list.add(e);
        }
        o.add("rules", list);
        return o;
    }

    public String toJsonText() {
        return toJson().toString();
    }

    /** The rules of a JSON text; what can't be read is left out and named in {@code problems}. Throws on text that is no JSON object. */
    public static ItemStatRules fromJsonText(String text, List<String> problems) {
        JsonElement el = JsonParser.parseString(text);
        if (!el.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        return fromJson(el.getAsJsonObject(), problems);
    }

    public static ItemStatRules fromJson(JsonObject o, List<String> problems) {
        boolean network = o.has("network") && o.get("network").isJsonPrimitive() && o.get("network").getAsJsonPrimitive().isBoolean() && o.get("network").getAsBoolean();
        List<Rule> rules = new ArrayList<>();
        JsonElement list = o.get("rules");
        if (list != null && list.isJsonArray()) {
            for (JsonElement el : list.getAsJsonArray()) {
                if (!el.isJsonObject()) {
                    problems.add("a rule is an object {\"item\": ..., \"<stat>\": ...}");
                    continue;
                }
                JsonObject e = el.getAsJsonObject();
                String target = e.has("item") && e.get("item").isJsonPrimitive() ? normalTarget(e.get("item").getAsString()) : "";
                if (target.isEmpty()) {
                    problems.add("a rule has no \"item\"");
                    continue;
                }
                EnumMap<ItemStat, Change> changes = new EnumMap<>(ItemStat.class);
                for (Map.Entry<String, JsonElement> entry : e.entrySet()) {
                    String key = entry.getKey();
                    if (key.equals("item") || key.startsWith("_")) continue;
                    ItemStat stat = ItemStat.byId(key);
                    if (stat == null) {
                        problems.add(target + ": \"" + key + "\" is no stat");
                        continue;
                    }
                    Change change = parseChange(stat, entry.getValue().isJsonPrimitive() ? entry.getValue().getAsString() : "", problems, target);
                    if (change != null) changes.put(stat, change);
                }
                if (changes.isEmpty()) continue;
                Rule rule = new Rule(target, changes);
                if (!rule.valid()) {
                    problems.add(target + " is no item id, #tag or pattern");
                    continue;
                }
                // one rule per target: a second entry for it adds to the first
                Rule before = null;
                for (Rule r : rules) if (r.target.equals(target)) before = r;
                if (before != null) {
                    EnumMap<ItemStat, Change> merged = new EnumMap<>(before.changes);
                    merged.putAll(changes);
                    rules.set(rules.indexOf(before), new Rule(target, merged));
                } else rules.add(rule);
            }
        } else if (list != null) problems.add("\"rules\" is a list");
        return new ItemStatRules(rules, network);
    }

    /** A value as written: {@code 9}, {@code x1.5} or {@code *1.5}; null (and a problem) when it doesn't read or the stat can't take it. */
    @Nullable
    public static Change parseChange(ItemStat stat, String raw, List<String> problems, String where) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        boolean multiply = s.startsWith("x") || s.startsWith("*");
        if (multiply) s = s.substring(1).trim();
        if (stat == ItemStat.MINING_LEVEL && !multiply) {
            switch (s) {
                case "wood", "wooden", "gold", "golden" -> s = "0";
                case "stone" -> s = "1";
                case "iron" -> s = "2";
                case "diamond" -> s = "3";
                case "netherite" -> s = "4";
                default -> { }
            }
        }
        double v;
        try {
            v = Double.parseDouble(s);
        } catch (NumberFormatException e) {
            problems.add(where + ": " + stat.id + " \"" + raw + "\" is no number (9 sets it, x1.5 multiplies the item's own)");
            return null;
        }
        if (!Double.isFinite(v)) {
            problems.add(where + ": " + stat.id + " must be a finite number");
            return null;
        }
        if (multiply) {
            if (!stat.canMultiply()) {
                problems.add(where + ": " + stat.id + " is set (0 wood to 4 netherite), not multiplied");
                return null;
            }
            if (v <= 0 || v > 100) {
                problems.add(where + ": " + stat.id + " x" + number(v) + " is out of range (above 0, at most 100)");
                return null;
            }
            return new Change(true, v);
        }
        if (v < stat.min || v > stat.max) {
            problems.add(where + ": " + stat.id + " " + number(v) + " is out of range (" + number(stat.min) + " to " + number(stat.max) + ")");
            return null;
        }
        return new Change(false, stat.whole() ? Math.rint(v) : v);
    }

    /** A target as the rules keep it: trimmed, a bare id given {@code minecraft:}. */
    public static String normalTarget(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty() || s.startsWith("#") || isPattern(s)) return s;
        ResourceLocation id = ResourceLocation.tryParse(s.toLowerCase(Locale.ROOT));
        return id == null ? s : id.toString();
    }

    static boolean isPattern(String s) {
        return s.indexOf('*') >= 0 || s.indexOf('?') >= 0 || (s.length() >= 2 && s.startsWith("/") && s.endsWith("/"));
    }

    /** A number without a needless fraction ({@code 9}, {@code 1.6}, {@code 0.125}). */
    public static String number(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e12) return String.valueOf((long) v);
        String s = String.format(Locale.ROOT, "%.3f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    @Override
    public String toString() {
        return rules.size() + " rule(s)" + (network ? ", shared with the network" : "");
    }
}
