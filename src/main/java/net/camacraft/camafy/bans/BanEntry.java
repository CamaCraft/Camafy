package net.camacraft.camafy.bans;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.config.IdMatcher;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * One ban: what it matches ({@link #item}: an id such as {@code minecraft:tnt}, a tag {@code #forge:dusts/redstone},
 * a mod wildcard {@code securitycraft:*} or any other {@link IdMatcher} pattern; {@link #nbt}: a partial match on the
 * stack's tag, absent for any stack of the item; {@link #except}: ids, tags or patterns a tag or wildcard leaves
 * alone), what it does ({@link #kinds}) and who made it and why ({@link #by}, {@link #when}, {@link #reason}, kept
 * in the file for the record). Since 0.1.141 it may name its {@link #group} ({@link BanGroup}); without one the list
 * puts it in a group by its author.
 *
 * @since 0.1.70
 */
public final class BanEntry {
    public final String item;
    public final Set<BanKind> kinds;
    public final @Nullable CompoundTag nbt;
    public final List<String> except;
    public final @Nullable String reason;
    public final @Nullable String by;
    public final @Nullable String when;
    /** The group it names ({@link BanGroup#sanitize}d), null when it names none (0.1.141). */
    public final @Nullable String group;
    private final IdMatcher<Item> matcher;
    private final IdMatcher<Item> exceptMatcher;

    /**
     * @throws IllegalArgumentException when {@code item} is nothing {@link IdMatcher} understands
     */
    public BanEntry(String item, Set<BanKind> kinds, @Nullable CompoundTag nbt, @Nullable List<String> except,
                    @Nullable String reason, @Nullable String by, @Nullable String when) {
        this(item, kinds, nbt, except, reason, by, when, null);
    }

    /**
     * An entry in a group (0.1.141).
     *
     * @throws IllegalArgumentException when {@code item} is nothing {@link IdMatcher} understands
     */
    public BanEntry(String item, Set<BanKind> kinds, @Nullable CompoundTag nbt, @Nullable List<String> except,
                    @Nullable String reason, @Nullable String by, @Nullable String when, @Nullable String group) {
        this.group = BanGroup.sanitize(group);
        this.item = item == null ? "" : item.trim();
        this.kinds = Collections.unmodifiableSet(kinds == null || kinds.isEmpty() ? EnumSet.copyOf(BanKind.ALL) : EnumSet.copyOf(kinds));
        this.nbt = nbt == null || nbt.isEmpty() ? null : nbt.copy();
        this.except = except == null ? List.of() : List.copyOf(except);
        this.reason = blankToNull(reason);
        this.by = blankToNull(by);
        this.when = blankToNull(when);
        this.matcher = IdMatcher.items("itembans", List.of(this.item));
        if (this.item.isEmpty() || matcher.isEmpty()) throw new IllegalArgumentException("'" + item + "' is not an item id, #tag or pattern");
        this.exceptMatcher = IdMatcher.items("itembans.except", this.except);
    }

    private static @Nullable String blankToNull(@Nullable String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** The ids it names when it names items by id alone; null for a tag, a wildcard or an expression. */
    @Nullable Set<net.minecraft.resources.ResourceLocation> onlyIds() {
        return matcher.onlyIds();
    }

    /** Whether this entry covers the item itself (the stack's tag not counted). */
    public boolean matchesItem(Item item) {
        return matcher.matches(item) && !exceptMatcher.matches(item);
    }

    /** Whether this entry covers the stack: its item, and its tag where the entry names one. */
    public boolean matches(ItemStack stack) {
        if (stack.isEmpty() || !matchesItem(stack.getItem())) return false;
        if (nbt == null) return true;
        CompoundTag tag = stack.getTag();
        return tag != null && NbtUtils.compareNbt(nbt, tag, true);
    }

    /** True when the entry names no tag (it then covers every stack of the item). */
    public boolean plain() {
        return nbt == null;
    }

    public boolean has(BanKind kind) {
        return kinds.contains(kind);
    }

    /** {@code all} or the kinds' keys. */
    public String kindsText() {
        return BanKind.describe(kinds);
    }

    /** The item with its tag, the way {@code /itemban remove} names it: {@code minecraft:potion{Potion:"minecraft:strong_harming"}}. */
    public String specText() {
        return nbt == null ? item : item + nbt;
    }

    /** A copy of this entry with other kinds. */
    public BanEntry withKinds(Set<BanKind> newKinds, @Nullable String newReason, @Nullable String newBy, @Nullable String newWhen) {
        return new BanEntry(item, newKinds, nbt, except, newReason == null ? reason : newReason, newBy == null ? by : newBy, newWhen == null ? when : newWhen, group);
    }

    /** A copy of this entry in another group (null: none of its own; 0.1.141). */
    public BanEntry withGroup(@Nullable String newGroup) {
        return new BanEntry(item, kinds, nbt, except, reason, by, when, newGroup);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("item", item);
        JsonArray k = new JsonArray();
        if (kinds.containsAll(BanKind.ALL)) {
            k.add("all");
            for (BanKind kind : BanKind.values()) if (kinds.contains(kind) && !BanKind.ALL.contains(kind)) k.add(kind.key);
        } else {
            for (BanKind kind : BanKind.values()) if (kinds.contains(kind)) k.add(kind.key);
        }
        o.add("kinds", k);
        if (nbt != null) o.addProperty("nbt", nbt.toString());
        if (!except.isEmpty()) {
            JsonArray e = new JsonArray();
            for (String s : except) e.add(s);
            o.add("except", e);
        }
        if (reason != null) o.addProperty("reason", reason);
        if (by != null) o.addProperty("by", by);
        if (when != null) o.addProperty("when", when);
        if (group != null) o.addProperty("group", group);
        return o;
    }

    /**
     * @throws IllegalArgumentException for a missing or bad {@code item}, an unknown kind or an unparsable {@code nbt}
     */
    public static BanEntry fromJson(JsonObject o) {
        String item = str(o, "item");
        if (item == null) throw new IllegalArgumentException("an entry without \"item\"");
        EnumSet<BanKind> kinds = EnumSet.noneOf(BanKind.class);
        JsonElement k = o.get("kinds");
        if (k == null || k.isJsonNull()) {
            kinds = EnumSet.copyOf(BanKind.ALL);
        } else if (k.isJsonArray()) {
            for (JsonElement e : k.getAsJsonArray()) kinds.addAll(BanKind.parse(e.getAsString()));
        } else {
            kinds.addAll(BanKind.parse(k.getAsString()));
        }
        CompoundTag nbt = null;
        JsonElement n = o.get("nbt");
        if (n != null && !n.isJsonNull()) {
            try {
                nbt = n.isJsonObject() ? TagParser.parseTag(n.toString()) : TagParser.parseTag(n.getAsString());
            } catch (CommandSyntaxException e) {
                throw new IllegalArgumentException("bad nbt for " + item + ": " + e.getMessage());
            }
        }
        List<String> except = new ArrayList<>();
        JsonElement x = o.get("except");
        if (x != null && x.isJsonArray()) {
            for (JsonElement e : x.getAsJsonArray()) except.add(e.getAsString());
        } else if (x != null && x.isJsonPrimitive()) {
            except.add(x.getAsString());
        }
        return new BanEntry(item, kinds, nbt, except, str(o, "reason"), str(o, "by"), str(o, "when"), str(o, "group"));
    }

    private static @Nullable String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? null : e.getAsString();
    }

    /** One line for {@code /itemban list}: the spec, the kinds, who and why. */
    public String describe() {
        StringBuilder sb = new StringBuilder(specText()).append(" (").append(kindsText()).append(')');
        if (!except.isEmpty()) sb.append(" except ").append(String.join(", ", except));
        if (group != null) sb.append(" [").append(group).append(']');
        if (by != null) sb.append(" by ").append(by);
        if (reason != null) sb.append(": ").append(reason);
        return sb.toString();
    }

    @Override
    public String toString() {
        return describe();
    }
}
