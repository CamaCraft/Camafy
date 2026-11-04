package net.camacraft.camafy.bans;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.util.io.JsonStore;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bans in force, an immutable snapshot: the entries, and whether operators or creative players are exempt. The
 * answer for an item without a tag is cached per item (entries without NBT are matched once per item; entries with
 * NBT are checked per stack, and there are few); {@link #clearCache} after a tag reload.
 *
 * @since 0.1.70
 */
public final class BanList {
    public static final int VERSION = 1;
    public static final BanList EMPTY = new BanList(List.of(), false, false);

    private final List<BanEntry> entries;
    public final boolean exemptOps;
    public final boolean exemptCreative;
    private final List<BanEntry> plainEntries = new ArrayList<>();
    private final List<BanEntry> nbtEntries = new ArrayList<>();
    private final int[] counts = new int[BanKind.values().length];
    private final Map<Item, Set<BanKind>> plainKinds = new ConcurrentHashMap<>();

    public BanList(List<BanEntry> entries, boolean exemptOps, boolean exemptCreative) {
        this.entries = List.copyOf(entries);
        this.exemptOps = exemptOps;
        this.exemptCreative = exemptCreative;
        for (BanEntry e : this.entries) {
            (e.plain() ? plainEntries : nbtEntries).add(e);
            for (BanKind k : e.kinds) counts[k.ordinal()]++;
        }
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

    /** Every kind some entry puts on this stack. */
    public Set<BanKind> kindsOf(ItemStack stack) {
        if (entries.isEmpty() || stack.isEmpty()) return Collections.emptySet();
        Set<BanKind> plain = plainKinds.computeIfAbsent(stack.getItem(), item -> {
            EnumSet<BanKind> k = EnumSet.noneOf(BanKind.class);
            for (BanEntry e : plainEntries) if (e.matchesItem(item)) k.addAll(e.kinds);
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

    /** Drops the per-item cache (tags changed). */
    public void clearCache() {
        plainKinds.clear();
    }

    /** A list with {@code entry} added, replacing an entry with the same item and tag. */
    public BanList with(BanEntry entry) {
        List<BanEntry> out = new ArrayList<>(entries.size() + 1);
        for (BanEntry e : entries) if (!e.specText().equals(entry.specText())) out.add(e);
        out.add(entry);
        return new BanList(out, exemptOps, exemptCreative);
    }

    /** A list without the entries whose item, or item with tag, reads {@code spec}. */
    public BanList without(String spec) {
        String s = spec == null ? "" : spec.trim();
        List<BanEntry> out = new ArrayList<>(entries.size());
        for (BanEntry e : entries) if (!e.item.equals(s) && !e.specText().equals(s)) out.add(e);
        return new BanList(out, exemptOps, exemptCreative);
    }

    /** A list with the other list's entries added (theirs replacing ours on the same spec), our exemptions kept. */
    public BanList merged(BanList other) {
        BanList out = this;
        for (BanEntry e : other.entries) out = out.with(e);
        return out;
    }

    public BanList withExemptions(boolean ops, boolean creative) {
        return new BanList(entries, ops, creative);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("version", VERSION);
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
        boolean ops = false, creative = false;
        JsonElement exempt = o.get("exempt");
        if (exempt != null && exempt.isJsonObject()) {
            JsonObject x = exempt.getAsJsonObject();
            ops = x.has("ops") && x.get("ops").getAsBoolean();
            creative = x.has("creative") && x.get("creative").getAsBoolean();
        }
        return new BanList(entries, ops, creative);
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
