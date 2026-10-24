package net.camacraft.camafy.world;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.DerivedLevelData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Dimensions as more than three ids. A server may have worlds made while it runs (Multiworld, anything on Nucleoid's
 * Fantasy: {@code multiworld:skyblock}, a minigame's arena world): a copy of the Nether is a Nether (its dimension type
 * is {@code minecraft:the_nether}) though its id isn't {@code minecraft:the_nether}, and it keeps its own weather and
 * time. Code that means "the Nether" asks {@link #kind} (or {@link #isNether}); a config list of dimensions goes through
 * {@link #matches}, so admins can name a world, every world of a namespace or every world of a kind. Since 0.1.45.
 */
public final class Dimensions {
    /** What a dimension is, by its dimension type: the vanilla three, or something else (a mod's own). */
    public enum Kind {
        OVERWORLD, NETHER, END, OTHER;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final Map<String, Pattern> PARSED = new ConcurrentHashMap<>();

    private Dimensions() {}

    /**
     * The level's kind by its dimension type (vanilla's overworld, overworld caves, nether and end types), falling back to
     * its id for a level whose type is a mod's own but whose id is vanilla's.
     */
    public static Kind kind(Level level) {
        return kind(level.dimension(), level.dimensionTypeId());
    }

    public static Kind kind(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type) {
        if (type != null) {
            if (type.equals(BuiltinDimensionTypes.OVERWORLD) || type.equals(BuiltinDimensionTypes.OVERWORLD_CAVES)) return Kind.OVERWORLD;
            if (type.equals(BuiltinDimensionTypes.NETHER)) return Kind.NETHER;
            if (type.equals(BuiltinDimensionTypes.END)) return Kind.END;
        }
        if (Level.OVERWORLD.equals(dimension)) return Kind.OVERWORLD;
        if (Level.NETHER.equals(dimension)) return Kind.NETHER;
        if (Level.END.equals(dimension)) return Kind.END;
        return Kind.OTHER;
    }

    public static boolean isOverworld(Level level) {
        return kind(level) == Kind.OVERWORLD;
    }

    public static boolean isNether(Level level) {
        return kind(level) == Kind.NETHER;
    }

    public static boolean isEnd(Level level) {
        return kind(level) == Kind.END;
    }

    /**
     * Whether the level keeps weather of its own: the overworld, and a world made at runtime with level data of its own
     * (Fantasy's worlds have their own rain and thunder). Vanilla's other dimensions share the overworld's.
     */
    public static boolean hasOwnWeather(ServerLevel level) {
        if (level.dimension().equals(Level.OVERWORLD)) return true;
        return !(level.getLevelData() instanceof DerivedLevelData) && level.getLevelData() != level.getServer().overworld().getLevelData();
    }

    /**
     * Whether a config list names this level. An entry is a dimension id ({@code minecraft:the_nether}), an id with
     * {@code *} wildcards ({@code multiworld:*}, {@code *:arena_*}; {@code *} alone is every dimension), {@code type:<dimension type id>} (every world of
     * that dimension type: {@code type:minecraft:the_nether}) or {@code kind:<overworld|nether|end|other>}. An id without
     * a namespace is vanilla's. Case doesn't matter; blank entries are skipped.
     */
    public static boolean matches(Level level, Collection<? extends String> entries) {
        return matches(level.dimension(), level.dimensionTypeId(), entries);
    }

    public static boolean matches(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type, Collection<? extends String> entries) {
        Objects.requireNonNull(dimension, "dimension");
        if (entries == null || entries.isEmpty()) return false;
        String id = dimension.location().toString();
        String typeId = type == null ? "" : type.location().toString();
        String kind = kind(dimension, type).key();
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) continue;
            String entry = raw.trim().toLowerCase(Locale.ROOT);
            if (entry.startsWith("kind:")) {
                if (entry.substring(5).trim().equals(kind)) return true;
            } else if (entry.startsWith("type:")) {
                if (glob(entry.substring(5).trim()).matcher(typeId).matches()) return true;
            } else if (glob(entry).matcher(id).matches()) {
                return true;
            }
        }
        return false;
    }

    /** {@link #matches} for a dimension id only (no level at hand): {@code type:} and {@code kind:} entries can't match it. */
    public static boolean matchesId(ResourceLocation dimension, Collection<? extends String> entries) {
        return matches(ResourceKey.create(Registries.DIMENSION, dimension), null, entries);
    }

    /** Entries of a list that aren't valid ({@link #matches}' grammar), for a config's validator or a startup warning. */
    public static List<String> invalidEntries(Collection<? extends String> entries) {
        List<String> bad = new ArrayList<>();
        if (entries == null) return bad;
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) continue;
            String entry = raw.trim().toLowerCase(Locale.ROOT);
            if (entry.startsWith("kind:")) {
                String k = entry.substring(5).trim();
                if (!List.of("overworld", "nether", "end", "other").contains(k)) bad.add(raw);
            } else {
                String id = entry.startsWith("type:") ? entry.substring(5).trim() : entry;
                if (ResourceLocation.tryParse(id.replace("*", "x")) == null) bad.add(raw);
            }
        }
        return bad;
    }

    /**
     * An id pattern. {@code *} alone is every dimension; a plain name without a namespace is vanilla's ({@code the_nether}
     * is {@code minecraft:the_nether}); a wildcard without one stands for any namespace ({@code arena_*}).
     */
    private static Pattern glob(String entry) {
        return PARSED.computeIfAbsent(entry, e -> {
            if (e.indexOf(':') >= 0) return Pattern.compile(toRegex(e));
            return Pattern.compile(e.indexOf('*') >= 0 ? "(.*:)?" + toRegex(e) : toRegex("minecraft:" + e));
        });
    }

    private static String toRegex(String glob) {
        StringBuilder out = new StringBuilder();
        for (char c : glob.toCharArray()) {
            if (c == '*') out.append(".*");
            else out.append(Pattern.quote(String.valueOf(c)));
        }
        return out.toString();
    }
}
