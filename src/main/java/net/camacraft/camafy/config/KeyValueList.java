package net.camacraft.camafy.config;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Parses {@code "id=number"} config lists (for example {@code "minecraft:cow=700"}). A comma is
 * accepted instead of {@code =} for older configs. Malformed entries are logged and skipped.
 */
public final class KeyValueList {
    private KeyValueList() {}

    public static Map<ResourceLocation, Double> parse(List<? extends String> entries, String label) {
        Map<ResourceLocation, Double> map = new HashMap<>();
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) continue;
            String entry = raw.trim();
            int idx = entry.indexOf('=');
            if (idx < 0) idx = entry.indexOf(',');
            if (idx <= 0) {
                Camafy.LOGGER.warn("[{}] Skipping malformed entry '{}' (expected id=value)", label, raw);
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(entry.substring(0, idx).trim());
            if (id == null) {
                Camafy.LOGGER.warn("[{}] Skipping entry with invalid id '{}'", label, raw);
                continue;
            }
            try {
                double value = Double.parseDouble(entry.substring(idx + 1).trim());
                if (!Double.isFinite(value)) throw new NumberFormatException("not finite");
                map.put(id, value);
            } catch (NumberFormatException e) {
                Camafy.LOGGER.warn("[{}] Skipping entry with invalid number '{}'", label, raw);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    /** Whether {@code entry} parses (for a config validator). */
    public static boolean isValid(Object entry) {
        if (!(entry instanceof String s)) return false;
        int idx = s.indexOf('=');
        if (idx < 0) idx = s.indexOf(',');
        if (idx <= 0 || ResourceLocation.tryParse(s.substring(0, idx).trim()) == null) return false;
        try {
            return Double.isFinite(Double.parseDouble(s.substring(idx + 1).trim()));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** A parsed map that follows {@code source}, re-parsing only when the list changes. */
    public static Cached cached(String label, Supplier<? extends List<? extends String>> source) {
        return new Cached(label, source);
    }

    public static final class Cached {
        private final String label;
        private final Supplier<? extends List<? extends String>> source;
        private List<? extends String> parsedFrom;
        private Map<ResourceLocation, Double> map = Map.of();

        private Cached(String label, Supplier<? extends List<? extends String>> source) {
            this.label = label;
            this.source = source;
        }

        public synchronized Map<ResourceLocation, Double> get() {
            List<? extends String> list;
            try {
                list = source.get();
            } catch (IllegalStateException e) {
                return map;
            }
            if (!list.equals(parsedFrom)) {
                parsedFrom = List.copyOf(list);
                map = parse(list, label);
            }
            return map;
        }
    }
}
