package net.camacraft.camafy.compat.thirst.purity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The rules of {@code config/camafy-waterpurity.json} (patch {@code water_purity_by_place}): what purity the water
 * of a place has. Purity is Thirst Was Taken's scale: 0 dirty, 1 slightly dirty, 2 acceptable, 3 purified.
 *
 * <p>A rule names where it holds and what it does there. Where: {@code "dimensions"} (a list in
 * {@link Dimensions#matches}' grammar: an id, wildcards, {@code type:<dimension type>}, {@code kind:overworld}),
 * {@code "biomes"} (ids with {@code *} wildcards, or {@code #namespace:tag}), {@code "above_y"} and {@code "below_y"}
 * (the water block's height, exclusive); every condition a rule gives must hold, one it leaves out always does. What:
 * exactly one of
 * <ul>
 * <li>{@code "purity"}: the water has this purity, still or running, whatever the mod says;</li>
 * <li>{@code "still"}: still water has this purity and running water is cleaner by the mod's own step for running
 * water (it replaces the mod's answer by height, which counts every dimension's water below Y 48 as cave water);</li>
 * <li>{@code "shift"}: the mod's own answer, so many steps cleaner (above zero) or dirtier (below).</li>
 * </ul>
 * The first rule that fits decides; where none fits the mod's own answer stands. Keys that start with an underscore
 * are comments. Immutable, so safe on any thread.
 *
 * @since 0.1.154
 */
public final class WaterPurityRules {
    public static final int DIRTY = 0, SLIGHTLY_DIRTY = 1, ACCEPTABLE = 2, PURIFIED = 3;
    public static final WaterPurityRules EMPTY = new WaterPurityRules(List.of(), List.of());

    public enum Effect { PURITY, STILL, SHIFT }

    /** One biome entry: a tag, or an id pattern. */
    public record BiomeEntry(@Nullable TagKey<Biome> tag, @Nullable Pattern id) {
        public boolean matches(Holder<Biome> biome) {
            if (tag != null) return biome.is(tag);
            ResourceKey<Biome> key = biome.unwrapKey().orElse(null);
            return key != null && id != null && id.matcher(key.location().toString()).matches();
        }
    }

    /** A rule: its conditions (an empty list or an absent bound always holds) and its effect. */
    public record Rule(List<String> dimensions, List<BiomeEntry> biomes, @Nullable Integer aboveY, @Nullable Integer belowY,
                       Effect effect, int value, String source) {

        public boolean fitsDimension(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type) {
            return dimensions.isEmpty() || Dimensions.matches(dimension, type, dimensions);
        }

        /** Whether the biome fits; a rule with biomes never fits an unknown biome (null). */
        public boolean fitsBiome(@Nullable Holder<Biome> biome) {
            if (biomes.isEmpty()) return true;
            if (biome == null) return false;
            for (BiomeEntry e : biomes) {
                if (e.matches(biome)) return true;
            }
            return false;
        }

        public boolean fitsHeight(int y) {
            return (aboveY == null || y > aboveY) && (belowY == null || y < belowY);
        }

        /**
         * The purity this rule gives water whose own answer from the mod is {@code modPurity}.
         *
         * @param running      whether the water flows (not a source block)
         * @param runningBonus the mod's step for running water ({@code runningWaterPurificationAmount})
         */
        public int apply(int modPurity, boolean running, int runningBonus) {
            return clamp(switch (effect) {
                case PURITY -> value;
                case STILL -> value + (running ? Math.max(0, runningBonus) : 0);
                case SHIFT -> modPurity + value;
            });
        }
    }

    private final List<Rule> rules;
    private final List<String> problems;

    private WaterPurityRules(List<Rule> rules, List<String> problems) {
        this.rules = List.copyOf(rules);
        this.problems = List.copyOf(problems);
    }

    public List<Rule> rules() {
        return rules;
    }

    /** What the file had that could not be read as a rule, one line each (the rule is left out). */
    public List<String> problems() {
        return problems;
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }

    /**
     * The first rule that fits, or null.
     *
     * @param biome the biome there, or null when it is not known (rules that name biomes are passed over)
     */
    @Nullable
    public Rule first(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type, @Nullable Holder<Biome> biome, int y) {
        for (Rule r : rules) {
            if (r.fitsHeight(y) && r.fitsDimension(dimension, type) && r.fitsBiome(biome)) return r;
        }
        return null;
    }

    public static int clamp(int purity) {
        return Math.max(DIRTY, Math.min(PURIFIED, purity));
    }

    /** "dirty", "slightly_dirty", "acceptable", "purified". */
    public static String name(int purity) {
        return switch (clamp(purity)) {
            case DIRTY -> "dirty";
            case SLIGHTLY_DIRTY -> "slightly_dirty";
            case ACCEPTABLE -> "acceptable";
            default -> "purified";
        };
    }

    // ---- reading ----------------------------------------------------------------------------------------------------

    /** Reads the file's text. Throws on text that is not a JSON object; a rule that cannot be read is a {@link #problems} line. */
    public static WaterPurityRules parse(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        List<Rule> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        JsonElement list = root.get("rules");
        if (list == null) return EMPTY;
        if (!list.isJsonArray()) {
            return new WaterPurityRules(out, List.of("\"rules\" is not a list"));
        }
        int n = 0;
        for (JsonElement el : list.getAsJsonArray()) {
            n++;
            if (!el.isJsonObject()) {
                problems.add("rule " + n + " is not an object");
                continue;
            }
            try {
                out.add(rule(el.getAsJsonObject(), n));
            } catch (RuntimeException ex) {
                problems.add("rule " + n + ": " + ex.getMessage());
            }
        }
        return new WaterPurityRules(out, problems);
    }

    private static Rule rule(JsonObject o, int n) {
        List<String> dimensions = strings(o, "dimensions");
        List<String> bad = Dimensions.invalidEntries(dimensions);
        if (!bad.isEmpty()) throw new IllegalArgumentException("not a dimension entry: " + bad);
        List<BiomeEntry> biomes = new ArrayList<>();
        for (String raw : strings(o, "biomes")) biomes.add(biome(raw));
        Integer above = o.has("above_y") ? o.get("above_y").getAsInt() : null;
        Integer below = o.has("below_y") ? o.get("below_y").getAsInt() : null;
        Effect effect = null;
        int value = 0;
        for (Effect e : Effect.values()) {
            String key = e.name().toLowerCase(Locale.ROOT);
            if (!o.has(key)) continue;
            if (effect != null) throw new IllegalArgumentException("more than one of \"purity\", \"still\", \"shift\"");
            effect = e;
            value = e == Effect.SHIFT ? o.get(key).getAsInt() : purity(o.get(key));
        }
        if (effect == null) throw new IllegalArgumentException("none of \"purity\", \"still\", \"shift\"");
        if (effect == Effect.SHIFT && (value < -3 || value > 3)) throw new IllegalArgumentException("\"shift\" is -3 to 3");
        return new Rule(List.copyOf(dimensions), List.copyOf(biomes), above, below, effect, value, "rule " + n);
    }

    /** A purity as a number 0 to 3 or as its name. */
    static int purity(JsonElement el) {
        if (el.getAsJsonPrimitive().isNumber()) {
            int v = el.getAsInt();
            if (v < DIRTY || v > PURIFIED) throw new IllegalArgumentException("a purity is 0 to 3");
            return v;
        }
        return switch (el.getAsString().trim().toLowerCase(Locale.ROOT).replace(' ', '_')) {
            case "dirty" -> DIRTY;
            case "slightly_dirty" -> SLIGHTLY_DIRTY;
            case "acceptable" -> ACCEPTABLE;
            case "purified", "pure" -> PURIFIED;
            default -> throw new IllegalArgumentException("not a purity: " + el.getAsString() + " (dirty, slightly_dirty, acceptable, purified)");
        };
    }

    private static List<String> strings(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        JsonElement el = o.get(key);
        if (el == null) return out;
        if (el.isJsonArray()) {
            JsonArray a = el.getAsJsonArray();
            for (JsonElement e : a) {
                if (!e.getAsString().isBlank()) out.add(e.getAsString().trim());
            }
        } else if (!el.getAsString().isBlank()) {
            out.add(el.getAsString().trim());
        }
        return out;
    }

    /**
     * A biome entry: {@code #namespace:tag}, or an id with {@code *} wildcards. A plain name without a namespace is
     * vanilla's; a wildcard without one stands for any namespace.
     */
    public static BiomeEntry biome(String raw) {
        String entry = raw.trim().toLowerCase(Locale.ROOT);
        if (entry.startsWith("#")) {
            ResourceLocation id = ResourceLocation.tryParse(entry.substring(1));
            if (id == null) throw new IllegalArgumentException("not a biome tag: " + raw);
            return new BiomeEntry(TagKey.create(Registries.BIOME, id), null);
        }
        if (ResourceLocation.tryParse(entry.replace("*", "x")) == null) throw new IllegalArgumentException("not a biome id: " + raw);
        if (entry.indexOf(':') < 0) entry = (entry.indexOf('*') >= 0 ? "*:" : "minecraft:") + entry;
        StringBuilder sb = new StringBuilder();
        String[] parts = entry.split("\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(".*");
            if (!parts[i].isEmpty()) sb.append(Pattern.quote(parts[i]));
        }
        return new BiomeEntry(null, Pattern.compile(sb.toString()));
    }
}
