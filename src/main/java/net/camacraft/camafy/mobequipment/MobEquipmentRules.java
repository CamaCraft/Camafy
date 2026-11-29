package net.camacraft.camafy.mobequipment;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.config.IdMatcher;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The mob equipment rules in force (0.1.134, patch {@code mob_equipment}), as {@code config/camafy-mobequipment.json}
 * holds them:
 * <pre>{@code
 * {"rules": [
 *   {"item": "/caverns_and_chasms:(waxed_)?(exposed_|weathered_|oxidized_)?copper_helmet/", "replace": "minecraft:copper_helmet"},
 *   {"item": "minecraft:diamond_sword", "deny": true, "mob": "#minecraft:skeletons", "slot": "mainhand", "chance": 0.5},
 *   {"item": "#forge:armors/helmets", "replace": "minecraft:leather_helmet", "dimension": "minecraft:the_nether"}]}
 * }</pre>
 * {@code item} is an id, a {@code #tag} or a pattern ({@link IdMatcher}); {@code mob} (optional) an entity id, tag or
 * pattern, or a list; {@code slot} (optional) {@code mainhand}, {@code offhand}, {@code hands}, {@code head},
 * {@code chest}, {@code legs}, {@code feet}, {@code armor} or a list; {@code dimension} (optional) Camafy's dimension
 * entries ({@link Dimensions#matches}); {@code replace} an item id, or {@code deny: true} for an empty slot; {@code chance}
 * (0 to 1, 1 by default) how often the rule acts. Where several rules fit one item in one slot, a rule by item id wins
 * over one by tag, which wins over one by pattern; among equals the later one. Only the winner's chance is rolled.
 */
public final class MobEquipmentRules {
    public static final MobEquipmentRules EMPTY = new MobEquipmentRules(List.of());

    /** How a rule names its items; the higher wins. */
    public enum Kind { PATTERN, TAG, EXACT }

    /** One rule. */
    public static final class Rule {
        public final int index;
        public final String item;
        public final Kind kind;
        @Nullable
        private final ResourceLocation itemId;
        @Nullable
        private final IdMatcher<Item> itemMatcher;
        @Nullable
        private final IdMatcher<EntityType<?>> mobs;
        public final List<String> mobText;
        public final Set<EquipmentSlot> slots;
        public final List<String> dimensions;
        /** The item put in its place, or null: the slot is left empty. */
        @Nullable
        public final Item replace;
        public final double chance;

        Rule(int index, String item, @Nullable List<String> mobs, Set<EquipmentSlot> slots, List<String> dimensions, @Nullable Item replace, double chance) {
            this.index = index;
            this.item = item;
            if (item.startsWith("#")) {
                kind = Kind.TAG;
                itemId = null;
                itemMatcher = IdMatcher.items("mob equipment", List.of(item));
            } else if (isPattern(item)) {
                kind = Kind.PATTERN;
                itemId = null;
                itemMatcher = IdMatcher.items("mob equipment", List.of(item));
            } else {
                kind = Kind.EXACT;
                itemId = ResourceLocation.tryParse(item);
                itemMatcher = null;
            }
            this.mobText = mobs == null ? List.of() : List.copyOf(mobs);
            this.mobs = mobs == null || mobs.isEmpty() ? null : IdMatcher.entities("mob equipment", mobs);
            this.slots = slots.isEmpty() ? EnumSet.allOf(EquipmentSlot.class) : EnumSet.copyOf(slots);
            this.dimensions = List.copyOf(dimensions);
            this.replace = replace;
            this.chance = chance;
        }

        boolean matchesItem(Item it) {
            if (kind == Kind.EXACT) return itemId != null && itemId.equals(BuiltInRegistries.ITEM.getKey(it));
            return itemMatcher != null && itemMatcher.matches(it);
        }

        boolean valid() {
            return kind == Kind.EXACT ? itemId != null && BuiltInRegistries.ITEM.containsKey(itemId) : itemMatcher != null && !itemMatcher.isEmpty();
        }

        /** Whether the rule's mob, slot and dimension conditions hold. */
        public boolean fits(EntityType<?> type, EquipmentSlot slot, @Nullable Level level) {
            if (!slots.contains(slot)) return false;
            if (mobs != null && !mobs.matches(type)) return false;
            return dimensions.isEmpty() || (level != null && Dimensions.matches(level, dimensions));
        }

        public String describe() {
            StringBuilder b = new StringBuilder(item).append(" -> ").append(replace == null ? "nothing" : String.valueOf(BuiltInRegistries.ITEM.getKey(replace)));
            if (!mobText.isEmpty()) b.append(", mobs ").append(String.join(" ", mobText));
            if (slots.size() < EquipmentSlot.values().length) {
                List<String> s = new ArrayList<>();
                for (EquipmentSlot slot : slots) s.add(slot.getName());
                b.append(", slots ").append(String.join(" ", s));
            }
            if (!dimensions.isEmpty()) b.append(", in ").append(String.join(" ", dimensions));
            if (chance < 1) b.append(", chance ").append(chance);
            return b.toString();
        }
    }

    private final List<Rule> rules;
    /** Per item, the rules that name it, best first (item kind, then later in the list). */
    private final ConcurrentHashMap<Item, List<Rule>> byItem = new ConcurrentHashMap<>();

    private MobEquipmentRules(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    public List<Rule> rules() {
        return rules;
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /** Tags changed: what each item comes to is worked out again. */
    public void clearCache() {
        byItem.clear();
    }

    /** The rule that decides this item in this slot of this mob, or null (its chance not yet rolled). */
    @Nullable
    public Rule decide(Item item, EntityType<?> type, EquipmentSlot slot, @Nullable Level level) {
        if (rules.isEmpty()) return null;
        List<Rule> candidates = byItem.computeIfAbsent(item, this::candidates);
        for (Rule r : candidates) if (r.fits(type, slot, level)) return r;
        return null;
    }

    private List<Rule> candidates(Item item) {
        List<Rule> out = new ArrayList<>();
        for (Rule r : rules) if (r.matchesItem(item)) out.add(r);
        out.sort((a, b) -> a.kind != b.kind ? b.kind.ordinal() - a.kind.ordinal() : b.index - a.index);
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    // ------------------------------------------------------------------ JSON

    public static MobEquipmentRules fromJsonText(String text, List<String> problems) {
        JsonElement el = JsonParser.parseString(text);
        if (!el.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        JsonObject o = el.getAsJsonObject();
        List<Rule> rules = new ArrayList<>();
        JsonElement list = o.get("rules");
        if (list == null) return new MobEquipmentRules(rules);
        if (!list.isJsonArray()) {
            problems.add("\"rules\" is a list");
            return new MobEquipmentRules(rules);
        }
        int i = 0;
        for (JsonElement e : list.getAsJsonArray()) {
            i++;
            if (!e.isJsonObject()) {
                problems.add("rule " + i + " is no object");
                continue;
            }
            Rule r = rule(rules.size(), i, e.getAsJsonObject(), problems);
            if (r != null) rules.add(r);
        }
        return new MobEquipmentRules(rules);
    }

    @Nullable
    private static Rule rule(int index, int n, JsonObject o, List<String> problems) {
        String where = "rule " + n;
        String item = str(o, "item");
        if (item.isEmpty()) {
            problems.add(where + " has no \"item\"");
            return null;
        }
        where = where + " (" + item + ")";
        for (String key : o.keySet()) {
            if (!key.startsWith("_") && !Set.of("item", "replace", "deny", "mob", "slot", "dimension", "chance").contains(key)) {
                problems.add(where + ": \"" + key + "\" means nothing (item, replace, deny, mob, slot, dimension, chance)");
            }
        }
        boolean deny = o.has("deny") && o.get("deny").isJsonPrimitive() && o.get("deny").getAsJsonPrimitive().isBoolean() && o.get("deny").getAsBoolean();
        String replaceText = str(o, "replace");
        Item replace = null;
        if (!replaceText.isEmpty()) {
            ResourceLocation id = ResourceLocation.tryParse(replaceText.toLowerCase(Locale.ROOT));
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id) || BuiltInRegistries.ITEM.get(id) == Items.AIR) {
                problems.add(where + ": no item " + replaceText + " to replace it with");
                return null;
            }
            replace = BuiltInRegistries.ITEM.get(id);
        }
        if (deny == (replace != null)) {
            problems.add(where + ": give either \"replace\": <item> or \"deny\": true");
            return null;
        }
        Set<EquipmentSlot> slots = EnumSet.noneOf(EquipmentSlot.class);
        for (String s : strings(o.get("slot"))) {
            switch (s.toLowerCase(Locale.ROOT)) {
                case "mainhand", "main_hand" -> slots.add(EquipmentSlot.MAINHAND);
                case "offhand", "off_hand" -> slots.add(EquipmentSlot.OFFHAND);
                case "hands", "hand" -> {
                    slots.add(EquipmentSlot.MAINHAND);
                    slots.add(EquipmentSlot.OFFHAND);
                }
                case "head" -> slots.add(EquipmentSlot.HEAD);
                case "chest" -> slots.add(EquipmentSlot.CHEST);
                case "legs" -> slots.add(EquipmentSlot.LEGS);
                case "feet" -> slots.add(EquipmentSlot.FEET);
                case "armor", "armour" -> {
                    slots.add(EquipmentSlot.HEAD);
                    slots.add(EquipmentSlot.CHEST);
                    slots.add(EquipmentSlot.LEGS);
                    slots.add(EquipmentSlot.FEET);
                }
                default -> problems.add(where + ": \"" + s + "\" is no slot (mainhand, offhand, hands, head, chest, legs, feet, armor)");
            }
        }
        double chance = 1;
        if (o.has("chance")) {
            try {
                chance = o.get("chance").getAsDouble();
            } catch (RuntimeException e) {
                chance = Double.NaN;
            }
            if (!(chance >= 0 && chance <= 1)) {
                problems.add(where + ": \"chance\" is a number from 0 to 1");
                return null;
            }
        }
        String target = normalTarget(item);
        Rule r = new Rule(index, target, strings(o.get("mob")), slots, strings(o.get("dimension")), replace, chance);
        if (!r.valid()) {
            problems.add(where + ": " + target + " is no item id, #tag or pattern");
            return null;
        }
        return r;
    }

    static String normalTarget(String raw) {
        String s = raw.trim();
        if (s.startsWith("#") || isPattern(s)) return s;
        ResourceLocation id = ResourceLocation.tryParse(s.toLowerCase(Locale.ROOT));
        return id == null ? s : id.toString();
    }

    static boolean isPattern(String s) {
        return s.indexOf('*') >= 0 || s.indexOf('?') >= 0 || (s.length() >= 2 && s.startsWith("/") && s.endsWith("/"));
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString().trim() : "";
    }

    private static List<String> strings(@Nullable JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e == null || e.isJsonNull()) return out;
        if (e.isJsonArray()) {
            for (JsonElement x : (JsonArray) e) if (x.isJsonPrimitive() && !x.getAsString().isBlank()) out.add(x.getAsString().trim());
        } else if (e.isJsonPrimitive() && !e.getAsString().isBlank()) out.add(e.getAsString().trim());
        return out;
    }

    @Override
    public String toString() {
        return rules.size() + " rule(s)";
    }
}
