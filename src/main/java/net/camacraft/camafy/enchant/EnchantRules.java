package net.camacraft.camafy.enchant;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.enchantment.Enchantment;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The rules of {@code config/camafy-enchantments.json}: what the pack changes about its enchantments.
 *
 * <pre>{@code
 * {
 *   "existing": "remove",
 *   "rules": [
 *     {"enchantment": "grappleunbound:doublejumpenchantment", "disabled": true, "reason": "WallJump Unbound's is the pack's"},
 *     {"enchantment": "miningmaster:*", "table": false, "trades": false, "loot": false, "anvil": false},
 *     {"enchantment": "minecraft:sharpness", "max_level": 4},
 *     {"enchantment": "#mymod:rare_ones", "weight": 1}
 *   ],
 *   "exclusive": [
 *     {"name": "life steal", "enchantments": ["ensorcellation:leech", "cardiac:lifesteal"]}
 *   ]
 * }
 * }</pre>
 *
 * A rule's {@code enchantment} is an id (vanilla's without a namespace), a whole mod ({@code "miningmaster:*"}), a tag
 * ({@code "#ns:path"}) or a pattern with {@code *} and {@code ?} over the whole id ({@code "*"} is every enchantment);
 * every field a rule leaves out is left as it was, and a later rule that matches
 * the same enchantment wins for the fields it sets. {@code max_level} only lowers a mod's own maximum. {@code
 * existing} is what happens to enchantments already on items: {@code "remove"} (a disabled one taken off, a level
 * above its cap lowered to it, when a player holds the item) or {@code "keep"}.
 *
 * @since 0.1.109
 */
public final class EnchantRules {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final EnchantRules EMPTY = new EnchantRules(true, List.of(), List.of());

    /** One rule: a selector and the fields it sets (null: not set). */
    public record Rule(String selector, @Nullable Boolean disabled, @Nullable Integer maxLevel,
                       Map<EnchantSource, Boolean> sources, @Nullable Integer weight, String reason) {
        public boolean matches(ResourceLocation id, Holder<Enchantment> holder) {
            return selectorMatches(selector, id, holder);
        }
    }

    /** A group of enchantments of which an item may carry only one. */
    public record Group(String name, List<String> members) {
        public boolean contains(ResourceLocation id, Holder<Enchantment> holder) {
            for (String m : members) if (selectorMatches(m, id, holder)) return true;
            return false;
        }
    }

    /** What the rules come to for one enchantment. */
    public record Setting(boolean disabled, @Nullable Integer maxLevel, Map<EnchantSource, Boolean> sources,
                          @Nullable Integer weight, List<String> groups, String reason) {
        public static final Setting NONE = new Setting(false, null, Map.of(), null, List.of(), "");

        public boolean allowedFrom(EnchantSource source) {
            return !disabled && sources.getOrDefault(source, true);
        }

        /** True when no source gives it (its own mod's gear may still carry it). */
        public boolean noSource() {
            for (EnchantSource s : EnchantSource.values()) if (s != EnchantSource.ANVIL && allowedFrom(s)) return false;
            return true;
        }

        public boolean changesAnything() {
            return disabled || maxLevel != null || !sources.isEmpty() || weight != null || !groups.isEmpty();
        }
    }

    public final boolean removeFromExisting;
    public final List<Rule> rules;
    public final List<Group> groups;

    public EnchantRules(boolean removeFromExisting, List<Rule> rules, List<Group> groups) {
        this.removeFromExisting = removeFromExisting;
        this.rules = List.copyOf(rules);
        this.groups = List.copyOf(groups);
    }

    public boolean isEmpty() {
        return rules.isEmpty() && groups.isEmpty();
    }

    /** The rules applied in order to one enchantment. */
    public Setting resolve(Enchantment enchantment) {
        ResourceLocation id = BuiltInRegistries.ENCHANTMENT.getKey(enchantment);
        if (id == null) return Setting.NONE;
        Holder<Enchantment> holder = BuiltInRegistries.ENCHANTMENT.wrapAsHolder(enchantment);
        boolean disabled = false;
        Integer max = null;
        Map<EnchantSource, Boolean> sources = new EnumMap<>(EnchantSource.class);
        Integer weight = null;
        String reason = "";
        for (Rule r : rules) {
            if (!r.matches(id, holder)) continue;
            if (r.disabled() != null) disabled = r.disabled();
            if (r.maxLevel() != null) max = r.maxLevel();
            sources.putAll(r.sources());
            if (r.weight() != null) weight = r.weight();
            if (!r.reason().isEmpty()) reason = r.reason();
        }
        List<String> in = new ArrayList<>();
        for (Group g : groups) if (g.contains(id, holder)) in.add(g.name());
        if (!disabled && max == null && sources.isEmpty() && weight == null && in.isEmpty()) return Setting.NONE;
        return new Setting(disabled, max, Map.copyOf(sources), weight, List.copyOf(in), reason);
    }

    // ---- selectors ------------------------------------------------------------------------------------------------

    static boolean selectorMatches(String selector, ResourceLocation id, Holder<Enchantment> holder) {
        if (selector == null || selector.isEmpty()) return false;
        if (selector.startsWith("#")) {
            ResourceLocation tag = ResourceLocation.tryParse(selector.substring(1));
            return tag != null && holder.is(TagKey.create(Registries.ENCHANTMENT, tag));
        }
        String full = id.toString();
        if (selector.indexOf('*') < 0 && selector.indexOf('?') < 0) {
            // an id; without a namespace, vanilla's
            return full.equals(selector.contains(":") ? selector : "minecraft:" + selector);
        }
        // a pattern over the whole id: "*" is every enchantment, "*lifesteal*" any mod's, "miningmaster:*" one mod's
        return glob(selector).matcher(full).matches();
    }

    private static Pattern glob(String glob) {
        StringBuilder re = new StringBuilder();
        for (char c : glob.toCharArray()) {
            if (c == '*') re.append(".*");
            else if (c == '?') re.append('.');
            else re.append(Pattern.quote(String.valueOf(c)));
        }
        return Pattern.compile(re.toString());
    }

    // ---- JSON -----------------------------------------------------------------------------------------------------

    public static EnchantRules fromJsonText(String text) {
        JsonElement root = JsonParser.parseString(text);
        if (!root.isJsonObject()) throw new IllegalArgumentException("the file must be one JSON object");
        JsonObject o = root.getAsJsonObject();
        String existing = o.has("existing") ? o.get("existing").getAsString().toLowerCase(Locale.ROOT) : "remove";
        if (!existing.equals("remove") && !existing.equals("keep")) {
            throw new IllegalArgumentException("\"existing\" is \"remove\" or \"keep\", not \"" + existing + "\"");
        }
        List<Rule> rules = new ArrayList<>();
        if (o.has("rules")) {
            for (JsonElement e : o.getAsJsonArray("rules")) {
                JsonObject r = e.getAsJsonObject();
                if (!r.has("enchantment")) throw new IllegalArgumentException("a rule without \"enchantment\": " + r);
                Map<EnchantSource, Boolean> sources = new EnumMap<>(EnchantSource.class);
                for (EnchantSource s : EnchantSource.values()) if (r.has(s.key)) sources.put(s, r.get(s.key).getAsBoolean());
                Integer max = r.has("max_level") ? r.get("max_level").getAsInt() : null;
                if (max != null && max < 1) throw new IllegalArgumentException("\"max_level\" below 1 in " + r + " (use \"disabled\")");
                Integer weight = r.has("weight") ? r.get("weight").getAsInt() : null;
                if (weight != null && weight < 1) throw new IllegalArgumentException("\"weight\" below 1 in " + r);
                rules.add(new Rule(r.get("enchantment").getAsString().trim(),
                        r.has("disabled") ? r.get("disabled").getAsBoolean() : null, max, sources, weight,
                        r.has("reason") ? r.get("reason").getAsString() : ""));
            }
        }
        List<Group> groups = new ArrayList<>();
        if (o.has("exclusive")) {
            int n = 0;
            for (JsonElement e : o.getAsJsonArray("exclusive")) {
                JsonObject g = e.getAsJsonObject();
                List<String> members = new ArrayList<>();
                for (JsonElement m : g.getAsJsonArray("enchantments")) members.add(m.getAsString().trim());
                if (members.size() < 2) throw new IllegalArgumentException("an exclusive group needs two enchantments or more: " + g);
                groups.add(new Group(g.has("name") ? g.get("name").getAsString() : "group " + (++n), members));
            }
        }
        return new EnchantRules(existing.equals("remove"), rules, groups);
    }

    public String toJsonText() {
        JsonObject o = new JsonObject();
        o.addProperty("existing", removeFromExisting ? "remove" : "keep");
        JsonArray rs = new JsonArray();
        for (Rule r : rules) {
            JsonObject j = new JsonObject();
            j.addProperty("enchantment", r.selector());
            if (r.disabled() != null) j.addProperty("disabled", r.disabled());
            if (r.maxLevel() != null) j.addProperty("max_level", r.maxLevel());
            for (Map.Entry<EnchantSource, Boolean> s : r.sources().entrySet()) j.addProperty(s.getKey().key, s.getValue());
            if (r.weight() != null) j.addProperty("weight", r.weight());
            if (!r.reason().isEmpty()) j.addProperty("reason", r.reason());
            rs.add(j);
        }
        o.add("rules", rs);
        JsonArray gs = new JsonArray();
        for (Group g : groups) {
            JsonObject j = new JsonObject();
            j.addProperty("name", g.name());
            JsonArray ms = new JsonArray();
            g.members().forEach(ms::add);
            j.add("enchantments", ms);
            gs.add(j);
        }
        o.add("exclusive", gs);
        return GSON.toJson(o);
    }

    @Override
    public String toString() {
        return rules.size() + " rule(s), " + groups.size() + " exclusive group(s)";
    }
}
