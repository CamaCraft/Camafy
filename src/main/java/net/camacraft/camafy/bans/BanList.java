package net.camacraft.camafy.bans;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.util.io.JsonStore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bans in force, an immutable snapshot: the entries, and whether operators or creative players are exempt. The
 * answer for an item without a tag is cached per item (entries without NBT are matched once per item; entries with
 * NBT are checked per stack, and there are few); {@link #clearCache} after a tag reload.
 *
 * <p>Groups (0.1.141): every entry is in one {@link BanGroup} ({@link #groupOf}); the groups the file describes come
 * first, in its order, then the others as their entries come. Each group has a bit (the first {@link #MAX_GROUPS};
 * more share the last bit), and the answer per item also says which groups put each kind on it
 * ({@link #groupMasksOf}), so a player who bypasses some groups ({@link BanGroupBypass}) costs one mask test per
 * check; nothing of that is computed while nobody bypasses a group.</p>
 *
 * @since 0.1.70
 */
public final class BanList {
    public static final int VERSION = 1;
    public static final BanList EMPTY = new BanList(List.of(), false, false);
    /** Groups with a bit of their own in a mask; the rest share the last one. */
    public static final int MAX_GROUPS = 64;

    private final List<BanEntry> entries;
    public final boolean exemptOps;
    public final boolean exemptCreative;
    private final List<BanEntry> plainEntries = new ArrayList<>();
    private final List<BanEntry> nbtEntries = new ArrayList<>();
    /** The plain entries that name items by id, by those ids, and the rest: a list of hundreds is asked about every item of the game. */
    private final Map<ResourceLocation, List<BanEntry>> plainById = new HashMap<>();
    private final List<BanEntry> plainOthers = new ArrayList<>();
    private final int[] counts = new int[BanKind.values().length];
    private final Map<Item, Set<BanKind>> plainKinds = new ConcurrentHashMap<>();
    /** The groups the file describes, by id, in its order (0.1.141). */
    private final Map<String, BanGroup> groups;
    /** Every group id with an entry or a description, described ones first; a group's index is its bit. */
    private final List<String> groupIds = new ArrayList<>();
    private final Map<String, Integer> groupIndex = new HashMap<>();
    /** Each entry's group (entries compare by identity). */
    private final Map<BanEntry, String> entryGroups = new IdentityHashMap<>();
    private final Map<String, Integer> groupCounts = new HashMap<>();
    /** Per item, per kind, the groups whose plain entries put that kind on it (filled only when a bypass by group asks). */
    private final Map<Item, long[]> plainMasks = new ConcurrentHashMap<>();

    public BanList(List<BanEntry> entries, boolean exemptOps, boolean exemptCreative) {
        this(entries, Map.of(), exemptOps, exemptCreative);
    }

    /** A list with group descriptions (0.1.141). */
    public BanList(List<BanEntry> entries, Map<String, BanGroup> groups, boolean exemptOps, boolean exemptCreative) {
        this.entries = List.copyOf(entries);
        this.exemptOps = exemptOps;
        this.exemptCreative = exemptCreative;
        Map<String, BanGroup> g = new LinkedHashMap<>();
        if (groups != null) for (BanGroup group : groups.values()) if (!group.id().equals(BanGroup.ALL)) g.put(group.id(), group);
        this.groups = Collections.unmodifiableMap(g);
        Map<String, String> byAuthor = authors(g);
        for (BanGroup group : g.values()) index(group.id());
        for (BanEntry e : this.entries) {
            (e.plain() ? plainEntries : nbtEntries).add(e);
            if (e.plain()) {
                Set<ResourceLocation> ids = e.onlyIds();
                if (ids == null) plainOthers.add(e);
                else for (ResourceLocation id : ids) plainById.computeIfAbsent(id, x -> new ArrayList<>()).add(e);
            }
            for (BanKind k : e.kinds) counts[k.ordinal()]++;
            String id = resolveGroup(e, byAuthor);
            index(id);
            entryGroups.put(e, id);
            groupCounts.merge(id, 1, Integer::sum);
        }
    }

    private static Map<String, String> authors(Map<String, BanGroup> groups) {
        Map<String, String> byAuthor = new HashMap<>();
        for (BanGroup group : groups.values()) for (String author : group.by()) byAuthor.putIfAbsent(author, group.id());
        return byAuthor;
    }

    private void index(String id) {
        if (groupIndex.containsKey(id)) return;
        groupIds.add(id);
        groupIndex.put(id, groupIds.size() - 1);
    }

    private static String resolveGroup(BanEntry e, Map<String, String> byAuthor) {
        if (e.group != null && !e.group.equals(BanGroup.ALL)) return e.group;
        if (e.by != null) {
            String declared = byAuthor.get(e.by);
            if (declared != null) return declared;
            String own = BanGroup.sanitize(e.by);
            if (own != null && !own.equals(BanGroup.ALL)) return own;
        }
        return BanGroup.OTHER;
    }

    // ---- groups (0.1.141) -------------------------------------------------------------------------------------------

    /** The group an entry is in: its own, the group that takes its author in, its author, or {@code other}. */
    public String groupOf(BanEntry entry) {
        String g = entryGroups.get(entry);
        return g != null ? g : resolveGroup(entry, authors(groups));
    }

    /** Every group id, the described ones first. */
    public List<String> groupIds() {
        return Collections.unmodifiableList(groupIds);
    }

    /** The group's description, or one with nothing but its id; null when the list has no such group. */
    public @Nullable BanGroup group(String id) {
        String g = BanGroup.sanitize(id);
        if (g == null || !groupIndex.containsKey(g)) return null;
        BanGroup described = groups.get(g);
        return described != null ? described : BanGroup.of(g);
    }

    /** The groups the file describes. */
    public Map<String, BanGroup> describedGroups() {
        return groups;
    }

    /** How many entries a group has. */
    public int groupSize(String id) {
        return groupCounts.getOrDefault(id, 0);
    }

    /** The entries in a group. */
    public List<BanEntry> entriesIn(String id) {
        List<BanEntry> out = new ArrayList<>();
        for (BanEntry e : entries) if (groupOf(e).equals(id)) out.add(e);
        return out;
    }

    /** The bit of a group in a mask, 0 for a group the list hasn't. */
    public long groupBit(String id) {
        Integer i = groupIndex.get(id);
        return i == null ? 0L : 1L << Math.min(i, MAX_GROUPS - 1);
    }

    private long bitOf(BanEntry e) {
        String g = entryGroups.get(e);
        return g == null ? 0L : groupBit(g);
    }

    /**
     * Per kind (by ordinal), the groups whose entries put that kind on this stack, as bits ({@link #groupBit}).
     * Cached per item for entries without NBT.
     */
    public long[] groupMasksOf(ItemStack stack) {
        int n = BanKind.values().length;
        if (entries.isEmpty() || stack.isEmpty()) return new long[n];
        long[] plain = plainMasks.computeIfAbsent(stack.getItem(), item -> {
            long[] m = new long[n];
            for (BanEntry e : plainEntriesOf(item)) {
                if (!e.matchesItem(item)) continue;
                long bit = bitOf(e);
                for (BanKind k : e.kinds) m[k.ordinal()] |= bit;
            }
            return m;
        });
        if (nbtEntries.isEmpty()) return plain;
        long[] m = plain.clone();
        for (BanEntry e : nbtEntries) {
            if (!e.matches(stack)) continue;
            long bit = bitOf(e);
            for (BanKind k : e.kinds) m[k.ordinal()] |= bit;
        }
        return m;
    }

    /** Whether {@code kind} is on this stack from a group that {@code bypassedGroups} (bits) leaves in force. */
    public boolean isBanned(ItemStack stack, BanKind kind, long bypassedGroups) {
        if (bypassedGroups == 0L) return isBanned(stack, kind);
        if (!isBanned(stack, kind)) return false;
        return (groupMasksOf(stack)[kind.ordinal()] & ~bypassedGroups) != 0L;
    }

    /** A list with this group description added or replaced (its entries unchanged); a bare one takes it away. */
    public BanList withGroupDescription(BanGroup group) {
        Map<String, BanGroup> g = new LinkedHashMap<>(groups);
        if (group.bare()) g.remove(group.id());
        else g.put(group.id(), group);
        return new BanList(entries, g, exemptOps, exemptCreative);
    }

    /** A list without a group: its entries and its description. */
    public BanList withoutGroup(String id) {
        List<BanEntry> out = new ArrayList<>(entries.size());
        for (BanEntry e : entries) if (!groupOf(e).equals(id)) out.add(e);
        Map<String, BanGroup> g = new LinkedHashMap<>(groups);
        g.remove(id);
        return new BanList(out, g, exemptOps, exemptCreative);
    }

    /** A list where every entry of a group has these kinds. */
    public BanList withGroupKinds(String id, Set<BanKind> kinds) {
        List<BanEntry> out = new ArrayList<>(entries.size());
        for (BanEntry e : entries) out.add(groupOf(e).equals(id) ? e.withKinds(kinds, null, null, null) : e);
        return new BanList(out, groups, exemptOps, exemptCreative);
    }

    /**
     * A list where a group is called {@code to}: its entries name {@code to} as their group and its description (if
     * any) moves with it. Into a group that exists, the two become one, under the description {@code to} has.
     */
    public BanList withGroupRenamed(String from, String to) {
        List<BanEntry> out = new ArrayList<>(entries.size());
        for (BanEntry e : entries) out.add(groupOf(e).equals(from) ? e.withGroup(to) : e);
        Map<String, BanGroup> g = new LinkedHashMap<>();
        for (BanGroup group : groups.values()) {
            if (group.id().equals(from)) {
                if (!groups.containsKey(to)) g.put(to, group.withId(to));
            } else {
                g.put(group.id(), group);
            }
        }
        return new BanList(out, g, exemptOps, exemptCreative);
    }

    /** A list where the entries whose item, or item with tag, reads {@code spec} are in {@code group}. */
    public BanList withEntriesMoved(String spec, String group) {
        String s = spec == null ? "" : spec.trim();
        List<BanEntry> out = new ArrayList<>(entries.size());
        for (BanEntry e : entries) out.add(e.item.equals(s) || e.specText().equals(s) ? e.withGroup(group) : e);
        return new BanList(out, groups, exemptOps, exemptCreative);
    }

    public List<BanEntry> entries() {
        return entries;
    }

    public int size() {
        return entries.size();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Whether any entry has this kind: handlers return at once when not. */
    public boolean has(BanKind kind) {
        return counts[kind.ordinal()] > 0;
    }

    public int count(BanKind kind) {
        return counts[kind.ordinal()];
    }

    /** The plain entries that can cover the item: those with its id and every one with a tag, wildcard or expression. */
    private Iterable<BanEntry> plainEntriesOf(Item item) {
        List<BanEntry> named = plainById.get(BuiltInRegistries.ITEM.getKey(item));
        if (named == null) return plainOthers;
        List<BanEntry> all = new ArrayList<>(named.size() + plainOthers.size());
        all.addAll(named);
        all.addAll(plainOthers);
        return all;
    }

    /** Every kind some entry puts on this stack. */
    public Set<BanKind> kindsOf(ItemStack stack) {
        if (entries.isEmpty() || stack.isEmpty()) return Collections.emptySet();
        Set<BanKind> plain = plainKinds.computeIfAbsent(stack.getItem(), item -> {
            EnumSet<BanKind> k = EnumSet.noneOf(BanKind.class);
            for (BanEntry e : plainEntriesOf(item)) if (e.matchesItem(item)) k.addAll(e.kinds);
            return k;
        });
        if (nbtEntries.isEmpty()) return plain;
        EnumSet<BanKind> k = EnumSet.noneOf(BanKind.class);
        k.addAll(plain);
        for (BanEntry e : nbtEntries) if (e.matches(stack)) k.addAll(e.kinds);
        return k;
    }

    public boolean isBanned(ItemStack stack, BanKind kind) {
        return has(kind) && kindsOf(stack).contains(kind);
    }

    /** The first entry that puts {@code kind} on the stack (for the notice's reason), or null. */
    public @Nullable BanEntry firstMatching(ItemStack stack, BanKind kind) {
        if (!has(kind)) return null;
        for (BanEntry e : entries) if (e.has(kind) && e.matches(stack)) return e;
        return null;
    }

    /** How many items have their group masks worked out (the tests: none while nobody bypasses a group). */
    public int maskCacheSize() {
        return plainMasks.size();
    }

    /** Drops the per-item cache (tags changed). */
    public void clearCache() {
        plainKinds.clear();
        plainMasks.clear();
    }

    /** A list with {@code entry} added, replacing an entry with the same item and tag. */
    public BanList with(BanEntry entry) {
        List<BanEntry> out = new ArrayList<>(entries.size() + 1);
        for (BanEntry e : entries) if (!e.specText().equals(entry.specText())) out.add(e);
        out.add(entry);
        return new BanList(out, groups, exemptOps, exemptCreative);
    }

    /** A list without the entries whose item, or item with tag, reads {@code spec}. */
    public BanList without(String spec) {
        String s = spec == null ? "" : spec.trim();
        List<BanEntry> out = new ArrayList<>(entries.size());
        for (BanEntry e : entries) if (!e.item.equals(s) && !e.specText().equals(s)) out.add(e);
        return new BanList(out, groups, exemptOps, exemptCreative);
    }

    /** A list with the other list's entries added (theirs replacing ours on the same spec), our exemptions kept. */
    public BanList merged(BanList other) {
        List<BanEntry> out = new ArrayList<>(entries);
        for (BanEntry e : other.entries) {
            out.removeIf(x -> x.specText().equals(e.specText()));
            out.add(e);
        }
        Map<String, BanGroup> g = new LinkedHashMap<>(groups);
        for (BanGroup group : other.groups.values()) g.putIfAbsent(group.id(), group);
        return new BanList(out, g, exemptOps, exemptCreative);
    }

    public BanList withExemptions(boolean ops, boolean creative) {
        return new BanList(entries, groups, ops, creative);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("version", VERSION);
        if (!groups.isEmpty()) {
            JsonObject g = new JsonObject();
            for (BanGroup group : groups.values()) g.add(group.id(), group.toJson());
            o.add("groups", g);
        }
        JsonArray bans = new JsonArray();
        for (BanEntry e : entries) bans.add(e.toJson());
        o.add("bans", bans);
        JsonObject exempt = new JsonObject();
        exempt.addProperty("ops", exemptOps);
        exempt.addProperty("creative", exemptCreative);
        o.add("exempt", exempt);
        return o;
    }

    public String toJsonText() {
        return JsonStore.GSON.toJson(toJson());
    }

    /**
     * @throws IllegalArgumentException naming the first bad entry
     */
    public static BanList fromJson(JsonObject o) {
        List<BanEntry> entries = new ArrayList<>();
        JsonElement bans = o.get("bans");
        if (bans != null && bans.isJsonArray()) {
            int i = 0;
            for (JsonElement e : bans.getAsJsonArray()) {
                i++;
                if (!e.isJsonObject()) throw new IllegalArgumentException("entry " + i + " is not an object");
                try {
                    entries.add(BanEntry.fromJson(e.getAsJsonObject()));
                } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException ex) {
                    throw new IllegalArgumentException("entry " + i + ": " + ex.getMessage());
                }
            }
        }
        Map<String, BanGroup> groups = new LinkedHashMap<>();
        JsonElement g = o.get("groups");
        if (g != null && g.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : g.getAsJsonObject().entrySet()) {
                try {
                    BanGroup group = BanGroup.fromJson(e.getKey(), e.getValue());
                    if (!group.id().equals(BanGroup.ALL)) groups.put(group.id(), group);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("group \"" + e.getKey() + "\": " + ex.getMessage());
                }
            }
        }
        boolean ops = false, creative = false;
        JsonElement exempt = o.get("exempt");
        if (exempt != null && exempt.isJsonObject()) {
            JsonObject x = exempt.getAsJsonObject();
            ops = x.has("ops") && x.get("ops").getAsBoolean();
            creative = x.has("creative") && x.get("creative").getAsBoolean();
        }
        return new BanList(entries, groups, ops, creative);
    }

    /**
     * @throws IllegalArgumentException for text that isn't a ban list
     */
    public static BanList fromJsonText(String text) {
        JsonElement e;
        try {
            e = JsonParser.parseString(text);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("not JSON: " + ex.getMessage());
        }
        if (!e.isJsonObject()) throw new IllegalArgumentException("not a JSON object");
        return fromJson(e.getAsJsonObject());
    }

    /** Whether the two lists say the same (entries and exemptions). */
    public boolean sameAs(BanList other) {
        return other != null && toJson().equals(other.toJson());
    }

    @Override
    public String toString() {
        return entries.size() + " ban(s)" + (exemptOps ? ", ops exempt" : "") + (exemptCreative ? ", creative exempt" : "");
    }
}
