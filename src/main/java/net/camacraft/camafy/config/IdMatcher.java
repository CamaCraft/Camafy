package net.camacraft.camafy.config;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Matches registry entries against a list a player typed into a config. Each entry is one of:
 * <ul>
 *   <li>an id: {@code minecraft:ice} (a bare {@code ice} means {@code minecraft:ice})</li>
 *   <li>a tag, with a leading hash: {@code #minecraft:logs}</li>
 *   <li>a wildcard, where {@code *} is any run of characters and {@code ?} any one:
 *   {@code minecraft:*_glass}, {@code create:*}, {@code *:*_ore}</li>
 *   <li>a regular expression between slashes, matched against the whole id:
 *   {@code /minecraft:(oak|spruce)_.*&#47;}</li>
 * </ul>
 * Bad entries are logged once and skipped, never thrown. Use {@link #cached} to follow a
 * config value: the list is recompiled only when its contents change.
 */
public final class IdMatcher<T> {
    private final Registry<T> registry;
    private final String label;
    private final Set<ResourceLocation> ids = new HashSet<>();
    private final List<TagKey<T>> tags = new ArrayList<>();
    private final List<Pattern> patterns = new ArrayList<>();

    private IdMatcher(Registry<T> registry, String label, List<? extends String> entries) {
        this.registry = registry;
        this.label = label;
        compile(entries);
    }

    public static <T> IdMatcher<T> of(Registry<T> registry, String label, List<? extends String> entries) {
        return new IdMatcher<>(registry, label, entries);
    }

    public static IdMatcher<Block> blocks(String label, List<? extends String> entries) {
        return of(BuiltInRegistries.BLOCK, label, entries);
    }

    public static IdMatcher<Item> items(String label, List<? extends String> entries) {
        return of(BuiltInRegistries.ITEM, label, entries);
    }

    public static IdMatcher<EntityType<?>> entities(String label, List<? extends String> entries) {
        return of(BuiltInRegistries.ENTITY_TYPE, label, entries);
    }

    /** A matcher that follows {@code source} (typically a config value's getter). */
    public static <T> Cached<T> cached(Registry<T> registry, String label, Supplier<? extends List<? extends String>> source) {
        return new Cached<>(registry, label, source);
    }

    public boolean isEmpty() {
        return ids.isEmpty() && tags.isEmpty() && patterns.isEmpty();
    }

    /** The ids it matches when it matches by id alone (no tag, wildcard or expression in it); null otherwise. */
    public @javax.annotation.Nullable Set<ResourceLocation> onlyIds() {
        return tags.isEmpty() && patterns.isEmpty() ? java.util.Collections.unmodifiableSet(ids) : null;
    }

    public boolean matches(T value) {
        if (isEmpty() || value == null) return false;
        ResourceLocation id = registry.getKey(value);
        if (id != null && ids.contains(id)) return true;
        if (!tags.isEmpty()) {
            Holder<T> holder = registry.wrapAsHolder(value);
            for (TagKey<T> tag : tags) {
                if (holder.is(tag)) return true;
            }
        }
        if (id != null && !patterns.isEmpty()) {
            String name = id.toString();
            for (Pattern pattern : patterns) {
                if (pattern.matcher(name).matches()) return true;
            }
        }
        return false;
    }

    /** Matches by id alone (tags can't be checked without the registry entry). */
    public boolean matchesId(ResourceLocation id) {
        if (id == null) return false;
        if (ids.contains(id)) return true;
        String name = id.toString();
        for (Pattern pattern : patterns) {
            if (pattern.matcher(name).matches()) return true;
        }
        T value = registry.get(id);
        return value != null && !tags.isEmpty() && matches(value);
    }

    private void compile(List<? extends String> entries) {
        for (String raw : entries) {
            String entry = raw == null ? "" : raw.trim();
            if (entry.isEmpty()) continue;

            if (entry.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(entry.substring(1));
                if (tag == null) {
                    Camafy.LOGGER.warn("[{}] '{}' is not a valid tag and was ignored", label, raw);
                    continue;
                }
                tags.add(TagKey.create(registry.key(), tag));
            } else if (entry.length() >= 2 && entry.startsWith("/") && entry.endsWith("/")) {
                addPattern(raw, entry.substring(1, entry.length() - 1));
            } else if (entry.indexOf('*') >= 0 || entry.indexOf('?') >= 0) {
                addPattern(raw, globToRegex(entry));
            } else {
                ResourceLocation id = ResourceLocation.tryParse(entry);
                if (id == null) {
                    Camafy.LOGGER.warn("[{}] '{}' is not a valid id and was ignored", label, raw);
                    continue;
                }
                ids.add(id);
            }
        }
    }

    private void addPattern(String raw, String regex) {
        try {
            patterns.add(Pattern.compile(regex));
        } catch (PatternSyntaxException e) {
            Camafy.LOGGER.warn("[{}] '{}' is not a valid pattern and was ignored: {}", label, raw, e.getDescription());
        }
    }

    /** A wildcard as a regular expression: everything literal except * and ?. */
    static String globToRegex(String glob) {
        StringBuilder regex = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        for (char c : glob.toCharArray()) {
            if (c == '*' || c == '?') {
                if (!literal.isEmpty()) {
                    regex.append(Pattern.quote(literal.toString()));
                    literal.setLength(0);
                }
                regex.append(c == '*' ? ".*" : ".");
            } else {
                literal.append(c);
            }
        }
        if (!literal.isEmpty()) regex.append(Pattern.quote(literal.toString()));
        return regex.toString();
    }

    /** An {@link IdMatcher} that recompiles whenever its source list changes. */
    public static final class Cached<T> {
        private final Registry<T> registry;
        private final String label;
        private final Supplier<? extends List<? extends String>> source;
        private List<String> compiledFrom;
        private IdMatcher<T> matcher;

        private Cached(Registry<T> registry, String label, Supplier<? extends List<? extends String>> source) {
            this.registry = registry;
            this.label = label;
            this.source = source;
        }

        public synchronized IdMatcher<T> get() {
            List<? extends String> list;
            try {
                list = source.get();
            } catch (IllegalStateException e) {
                list = List.of(); // config not loaded yet
            }
            if (matcher == null || !list.equals(compiledFrom)) {
                compiledFrom = new ArrayList<>(list);
                matcher = new IdMatcher<>(registry, label, list);
            }
            return matcher;
        }

        public boolean matches(T value) {
            return get().matches(value);
        }
    }
}
