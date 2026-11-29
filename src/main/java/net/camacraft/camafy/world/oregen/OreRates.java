package net.camacraft.camafy.world.oregen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Ore generation rates (patch {@code ore_rates}, {@code config/camafy-oregen.json}): how often chosen ores generate,
 * lowered or raised, for any mod's ores. A rate is a factor on how many veins a placed feature makes: 0.5 keeps half
 * of them, 2 makes as many again beside them, 0 turns the ore off. Rules name a placed feature by id ({@code
 * "features"}, wildcards: {@code minecraft:ore_diamond*}, {@code *:ore_*_buried}, a bare {@code ore_iron*} in any
 * namespace) or the ore blocks of a placed feature's {@code minecraft:ore} configuration ({@code "blocks"}, wildcards
 * too); the first rule that fits, features before blocks and in file order, decides.
 *
 * <p>Each vein is judged on its own by a hash of the world's seed, the feature and the vein's position, never by
 * the generation's random (so nothing else's random numbers shift) and never by chance at run time: the same seed
 * gives the same veins whichever thread or order the chunks are made in (C2ME). It acts only when a chunk's features
 * are made, so chunks already generated keep their ore. The file is read once, on first use, and a change takes a
 * restart. Extra veins of a rate above 1 are placed 4 blocks or less from the vein they follow.
 *
 * <p>Thread-safe: the rules are immutable and the per-feature answers a concurrent map; the scope of the placed
 * feature being made is per thread.
 *
 * <p>Since 0.1.137.
 */
public final class OreRates {
    public static final String FILE = "camafy-oregen.json";
    private static final Rules NONE = new Rules(List.of(), List.of());
    private static volatile Rules rules;
    private static final Map<ResourceLocation, Double> BY_FEATURE = new ConcurrentHashMap<>();
    private static final ThreadLocal<ArrayDeque<Scope>> SCOPES = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<Boolean> EXTRA = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** The factor of the placed feature being made on this thread, and the hash of its id. */
    public record Scope(double factor, long featureHash) {}

    public record Rule(Pattern pattern, double factor) {}

    public record Rules(List<Rule> features, List<Rule> blocks) {
        boolean isEmpty() {
            return features.isEmpty() && blocks.isEmpty();
        }
    }

    private OreRates() {}

    // ---- the file ---------------------------------------------------------------------------------------------------

    private static Rules rules() {
        Rules r = rules;
        if (r != null) return r;
        synchronized (OreRates.class) {
            if (rules == null) rules = load();
            return rules;
        }
    }

    private static Rules load() {
        Path file = FMLPaths.CONFIGDIR.get().resolve(FILE);
        try {
            if (!Files.exists(file)) Files.writeString(file, defaultFile(), StandardCharsets.UTF_8);
            Rules read = parse(Files.readString(file, StandardCharsets.UTF_8));
            Camafy.LOGGER.info("[Camafy] ore rates: {} feature rule(s), {} block rule(s) from {}", read.features.size(), read.blocks.size(), FILE);
            return read;
        } catch (IOException | RuntimeException ex) {
            Camafy.LOGGER.warn("[Camafy] ore rates: {} cannot be read, every ore generates as usual: {}", FILE, ex.toString());
            return NONE;
        }
    }

    static String defaultFile() {
        return "{\n"
                + "  \"_about\": \"Factor on how many veins a placed feature makes: 0.5 keeps half, 2 makes as many again, 0 turns it off. "
                + "A key is an id with * wildcards (a bare name matches in any namespace). The first rule that fits wins; features before blocks. "
                + "Judged per vein from the world seed: the same seed gives the same ore. Only chunks generated after a change are affected; "
                + "a change takes a restart. Example: \\\"minecraft:ore_diamond*\\\": 0.5\",\n"
                + "  \"features\": {\n  },\n"
                + "  \"blocks\": {\n  }\n"
                + "}\n";
    }

    public static Rules parse(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        return new Rules(rulesOf(root, "features"), rulesOf(root, "blocks"));
    }

    private static List<Rule> rulesOf(JsonObject root, String key) {
        List<Rule> out = new ArrayList<>();
        if (!root.has(key) || !root.get(key).isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject(key).entrySet()) {
            if (!e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isNumber()) continue;
            double f = e.getValue().getAsDouble();
            if (!(f >= 0.0) || Double.isInfinite(f)) continue;
            out.add(new Rule(wildcard(e.getKey().trim().toLowerCase(Locale.ROOT)), Math.min(f, 16.0)));
        }
        return out;
    }

    /** An id pattern with * wildcards; a name without a namespace matches in any. */
    public static Pattern wildcard(String glob) {
        if (glob.indexOf(':') < 0) glob = "*:" + glob;
        StringBuilder sb = new StringBuilder();
        String[] parts = glob.split("\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(".*");
            if (!parts[i].isEmpty()) sb.append(Pattern.quote(parts[i]));
        }
        return Pattern.compile(sb.toString());
    }

    /** For tests: uses these rules in place of the file's (null reads the file again). */
    public static void useRulesForTest(Rules replacement) {
        synchronized (OreRates.class) {
            rules = replacement;
            BY_FEATURE.clear();
        }
    }

    // ---- answers ----------------------------------------------------------------------------------------------------

    /** Whether the patch is on and has any rule: the cheap test every placed feature makes first. */
    public static boolean active() {
        return Patches.isOn("ore_rates") && !rules().isEmpty();
    }

    /**
     * The factor for a placed feature (1 when no rule fits), by its id and, failing that, the ore blocks of its
     * configured feature when that is a {@code minecraft:ore}. Cached per id.
     */
    public static double factor(ResourceLocation id, FeatureConfiguration config) {
        Double cached = BY_FEATURE.get(id);
        if (cached != null) return cached;
        double f = resolve(rules(), id.toString(), config);
        BY_FEATURE.put(id, f);
        return f;
    }

    public static double resolve(Rules r, String name, FeatureConfiguration config) {
        for (Rule rule : r.features) {
            if (rule.pattern.matcher(name).matches()) return rule.factor;
        }
        if (!r.blocks.isEmpty() && config instanceof OreConfiguration ore) {
            for (Rule rule : r.blocks) {
                for (OreConfiguration.TargetBlockState target : ore.targetStates) {
                    if (rule.pattern.matcher(BuiltInRegistries.BLOCK.getKey(target.state.getBlock()).toString()).matches()) return rule.factor;
                }
            }
        }
        return 1.0;
    }

    // ---- scopes -----------------------------------------------------------------------------------------------------

    public static void push(Scope scope) {
        ArrayDeque<Scope> stack = SCOPES.get();
        if (stack.size() > 32) stack.clear();
        stack.push(scope);
    }

    public static void pop() {
        ArrayDeque<Scope> stack = SCOPES.get();
        if (!stack.isEmpty()) stack.pop();
    }

    /** The scope of the placed feature being made on this thread, null outside one or when it has no rate. */
    public static Scope current() {
        Scope s = SCOPES.get().peek();
        return s == null || s.factor == 1.0 ? null : s;
    }

    public static boolean placingExtra() {
        return EXTRA.get();
    }

    public static void placingExtra(boolean value) {
        EXTRA.set(value);
    }

    // ---- the dice ---------------------------------------------------------------------------------------------------

    /** A number in [0, 1) from the seed, the feature and a position: the same on every thread and in every order. */
    public static double roll(long seed, long featureHash, long x, long y, long z, int salt) {
        long h = seed ^ featureHash * 0x9E3779B97F4A7C15L;
        h = mix(h ^ x * 0xC2B2AE3D27D4EB4FL);
        h = mix(h ^ y * 0x165667B19E3779F9L);
        h = mix(h ^ z * 0x27D4EB2F165667C5L);
        h = mix(h + salt * 0x9E3779B97F4A7C15L);
        return (h >>> 11) * 0x1.0p-53;
    }

    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
