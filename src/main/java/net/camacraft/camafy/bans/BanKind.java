package net.camacraft.camafy.bans;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a ban does. An entry carries any set of these; {@code all} in a file or a command means the first seven
 * ({@link #ALL}), as it always did: the kinds added since ({@link #TRADE}, {@link #OPEN}, 0.1.141) are named
 * ({@code all+open}), so a file's {@code all} bans don't start refusing placed blocks.
 *
 * @since 0.1.70
 */
public enum BanKind {
    RECIPE("recipe", "every recipe that makes the item is removed (the clients' recipe books and JEI follow), and villagers and wandering traders no longer offer it"),
    INVENTORY("inventory", "the item is taken out of players' inventories, ender chests, open containers and item-held containers"),
    PICKUP("pickup", "the item can't be picked up, and one dropped or spawned on the ground vanishes"),
    USE("use", "the item can't be used: right and left clicks with it do nothing"),
    PLACE("place", "a block item can't be placed"),
    JEI("jei", "the item is hidden from JEI's item list on clients with Camafy"),
    CREATIVE("creative", "the item is left out of the creative tabs and creative search on clients with Camafy"),
    TRADE("trade", "villagers and wandering traders no longer offer it (their new offers; the recipe kind does this too), while its recipes stay"),
    OPEN("open", "a placed block of the item can't be opened, used or broken: right clicks on it and breaking it are refused");

    /** What {@code all} means: the kinds there were before 0.1.141. */
    public static final Set<BanKind> ALL = Collections.unmodifiableSet(EnumSet.of(RECIPE, INVENTORY, PICKUP, USE, PLACE, JEI, CREATIVE));
    private static final BanKind[] VALUES = values();

    public final String key;
    public final String about;

    BanKind(String key, String about) {
        this.key = key;
        this.about = about;
    }

    /** The kind with this key ({@code recipe}, {@code jei}, ...), or null. */
    public static @Nullable BanKind byKey(String key) {
        if (key == null) return null;
        String k = key.trim().toLowerCase(Locale.ROOT);
        for (BanKind kind : VALUES) if (kind.key.equals(k)) return kind;
        return null;
    }

    /** The keys, {@code all} first: what a command completes. */
    public static List<String> keys() {
        List<String> out = new ArrayList<>();
        out.add("all");
        for (BanKind kind : VALUES) out.add(kind.key);
        return out;
    }

    /**
     * Kinds from text: {@code all}, or keys separated by commas, spaces or plus signs ({@code recipe,jei}). Blank or
     * null means all.
     *
     * @throws IllegalArgumentException naming the first unknown word
     */
    public static EnumSet<BanKind> parse(@Nullable String text) {
        EnumSet<BanKind> kinds = EnumSet.noneOf(BanKind.class);
        if (text == null || text.isBlank()) return EnumSet.copyOf(ALL);
        for (String word : text.split("[,+\\s]+")) {
            if (word.isEmpty()) continue;
            if (word.equalsIgnoreCase("all")) {
                kinds.addAll(ALL);
                continue;
            }
            BanKind kind = byKey(word);
            if (kind == null) throw new IllegalArgumentException(word);
            kinds.add(kind);
        }
        if (kinds.isEmpty()) return EnumSet.copyOf(ALL);
        return kinds;
    }

    /** {@code all} when the set holds {@link #ALL} (with {@code +} and any later kind beside), else the keys joined with commas. */
    public static String describe(Set<BanKind> kinds) {
        boolean all = kinds.containsAll(ALL);
        StringBuilder sb = new StringBuilder(all ? "all" : "");
        for (BanKind kind : VALUES) {
            if (!kinds.contains(kind) || (all && ALL.contains(kind))) continue;
            if (all) {
                sb.append('+').append(kind.key);
                continue;
            }
            if (!sb.isEmpty()) sb.append(',');
            sb.append(kind.key);
        }
        return sb.toString();
    }
}
