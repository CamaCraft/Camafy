package net.camacraft.camafy.weight;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.IdMatcher;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A {@code "key=value"} config list whose keys may be anything {@link IdMatcher} understands:
 * an id ({@code minecraft:cow}), a tag ({@code #minecraft:skeletons}), a wildcard
 * ({@code somemod:*}) or a {@code /regex/}. {@link net.camacraft.camafy.config.KeyValueList}
 * only takes plain ids, and "every entity from this mod weighs 200 kg" is exactly the kind of
 * line a modpack wants to write.
 *
 * <p>An exact id always beats a pattern; among patterns the first one listed wins. A comma is
 * accepted instead of {@code =}. Lookups walk the patterns, so callers cache per registry entry.
 */
final class IdValueTable<T> {
    private final Registry<T> registry;
    private final Map<ResourceLocation, Double> exact;
    private final List<PatternValue<T>> patterns;

    private record PatternValue<T>(IdMatcher<T> matcher, double value) {}

    private IdValueTable(Registry<T> registry, Map<ResourceLocation, Double> exact, List<PatternValue<T>> patterns) {
        this.registry = registry;
        this.exact = exact;
        this.patterns = patterns;
    }

    static <T> IdValueTable<T> parse(Registry<T> registry, String label, List<? extends String> entries) {
        Map<ResourceLocation, Double> exact = new HashMap<>();
        List<PatternValue<T>> patterns = new ArrayList<>();
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) continue;
            int sep = separator(raw);
            if (sep <= 0) {
                Camafy.LOGGER.warn("[{}] Skipping malformed entry '{}' (expected key=value)", label, raw);
                continue;
            }
            String key = raw.substring(0, sep).trim();
            double value = number(raw.substring(sep + 1));
            if (Double.isNaN(value)) {
                Camafy.LOGGER.warn("[{}] Skipping entry '{}': the value must be a number of 0 or more", label, raw);
                continue;
            }
            if (isPlainId(key)) {
                ResourceLocation id = ResourceLocation.tryParse(key);
                if (id == null) {
                    Camafy.LOGGER.warn("[{}] Skipping entry with invalid id '{}'", label, raw);
                } else {
                    exact.put(id, value);
                }
            } else {
                IdMatcher<T> matcher = IdMatcher.of(registry, label, List.of(key)); // logs its own errors
                if (!matcher.isEmpty()) patterns.add(new PatternValue<>(matcher, value));
            }
        }
        return new IdValueTable<>(registry, Map.copyOf(exact), List.copyOf(patterns));
    }

    /** The configured value for {@code value}, or NaN when no entry covers it. */
    double get(T value) {
        ResourceLocation id = registry.getKey(value);
        if (id != null) {
            Double hit = exact.get(id);
            if (hit != null) return hit;
        }
        for (PatternValue<T> pattern : patterns) {
            if (pattern.matcher.matches(value)) return pattern.value;
        }
        return Double.NaN;
    }

    /** Whether {@code entry} would parse (the config's element validator). */
    static boolean isValidEntry(Object entry) {
        if (!(entry instanceof String s)) return false;
        int sep = separator(s);
        if (sep <= 0 || Double.isNaN(number(s.substring(sep + 1)))) return false;
        return isValidKey(s.substring(0, sep).trim());
    }

    /** Whether {@code key} is an id, #tag, wildcard or /regex/ that {@link IdMatcher} accepts. */
    static boolean isValidKey(String key) {
        if (key.isEmpty()) return false;
        if (key.startsWith("#")) return ResourceLocation.tryParse(key.substring(1)) != null;
        if (key.length() >= 2 && key.startsWith("/") && key.endsWith("/")) {
            try {
                Pattern.compile(key.substring(1, key.length() - 1));
                return true;
            } catch (PatternSyntaxException e) {
                return false;
            }
        }
        if (key.indexOf('*') >= 0 || key.indexOf('?') >= 0) return true;
        return ResourceLocation.tryParse(key) != null;
    }

    /** The key part of an entry, or null if it has none (used when merging imported lists). */
    static String keyOf(String entry) {
        int sep = separator(entry);
        return sep <= 0 ? null : entry.substring(0, sep).trim();
    }

    private static boolean isPlainId(String key) {
        return !key.startsWith("#") && !key.startsWith("/") && key.indexOf('*') < 0 && key.indexOf('?') < 0;
    }

    /** The last '=' (else the last ','): a number never contains either, a regex key might. */
    private static int separator(String entry) {
        int idx = entry.lastIndexOf('=');
        return idx >= 0 ? idx : entry.lastIndexOf(',');
    }

    private static double number(String text) {
        try {
            double value = Double.parseDouble(text.trim());
            return Double.isFinite(value) && value >= 0.0 ? value : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
