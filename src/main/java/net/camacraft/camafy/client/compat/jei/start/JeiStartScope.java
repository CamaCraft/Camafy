package net.camacraft.camafy.client.compat.jei.start;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * What is shared while JEI starts, and only then (patch {@code jei_faster_start}).
 *
 * <p>JEI keeps every ingredient of every recipe as an item and a tag of its own, and copies the tag twice to get there.
 * With Iron's Spells' arcane anvil (each imbueable item with each spell at each level, twice) that is some 850,000 of
 * them holding 2.7 million tags, all but a few thousand of them equal: about 700 MB of the client's memory for as long
 * as it plays. JEI never changes a tag it keeps (an item handed out gets a copy), so equal ones can be one object.</p>
 *
 * <p>The table of tags lives from the head of {@code JeiStarter.start} to its end; the tags stay with JEI, the table
 * goes. The items JEI makes from its ingredients on the way are kept in a small table instead of JEI's own cache, which
 * holds everything read within the last second and spent more time expiring entries than finding them.</p>
 */
public final class JeiStartScope {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int STACKS = 1 << 16;

    private static volatile Scope current;

    private JeiStartScope() {
    }

    public static void begin() {
        ServerRules.await();
        current = new Scope(Thread.currentThread());
    }

    public static void end() {
        Scope scope = current;
        current = null;
        JeiBrewingLookup.clear();
        if (scope != null) {
            LOGGER.info("JEI started with {} different tags for the {} ingredients with one ({} items changed on the way made anew)",
                    scope.tags.size(), scope.asked.sum(), scope.changed);
        }
    }

    public static boolean active() {
        return current != null;
    }

    /** The tag JEI keeps for {@code tag}: the equal one it keeps already, or a copy of its own. Null outside a start. */
    public static CompoundTag kept(CompoundTag tag) {
        Scope scope = current;
        if (scope == null) return null;
        scope.asked.increment();
        return scope.keep(tag);
    }

    /**
     * The item of an ingredient, made anew when it left the table or when somebody changed it: mods write on the items
     * they are shown (an anvil's or a grindstone's input), and an item kept that way would be wrong for everyone after
     * them. Null outside a start, and on any other thread.
     */
    public static ItemStack stack(Object ingredient, Supplier<ItemStack> maker) {
        Scope scope = current;
        if (scope == null || scope.thread != Thread.currentThread()) return null;
        int slot = System.identityHashCode(ingredient) & (STACKS - 1);
        if (scope.keys[slot] == ingredient) {
            ItemStack known = scope.stacks[slot];
            if (known.getCount() == scope.counts[slot] && sameTag(known.getTag(), scope.madeWith[slot])) return known;
            if (scope.changed++ < 5) LOGGER.info("JEI's {} was changed while it started: {} is now {}", known, scope.madeWith[slot], known.getTag());
        }
        ItemStack made = maker.get();
        scope.keys[slot] = ingredient;
        scope.stacks[slot] = made;
        scope.counts[slot] = made.getCount();
        CompoundTag tag = made.getTag();
        scope.madeWith[slot] = tag == null || tag.isEmpty() ? null : scope.keep(tag);
        return made;
    }

    private static boolean sameTag(CompoundTag now, CompoundTag before) {
        return before == null ? now == null || now.isEmpty() : before.equals(now);
    }

    /** The scope's own map for a compat that builds the same tag many times over; null outside a start. */
    static ConcurrentHashMap<Object, Object> values() {
        Scope scope = current;
        return scope == null ? null : scope.values;
    }

    private static final class Scope {
        final Thread thread;
        final ConcurrentHashMap<CompoundTag, CompoundTag> tags = new ConcurrentHashMap<>(16384);
        final ConcurrentHashMap<Object, Object> values = new ConcurrentHashMap<>();
        final LongAdder asked = new LongAdder();
        final Object[] keys = new Object[STACKS];
        final ItemStack[] stacks = new ItemStack[STACKS];
        final int[] counts = new int[STACKS];
        final CompoundTag[] madeWith = new CompoundTag[STACKS];
        int changed;

        Scope(Thread thread) {
            this.thread = thread;
        }

        CompoundTag keep(CompoundTag tag) {
            CompoundTag known = tags.get(tag);
            if (known != null) return known;
            CompoundTag copy = tag.copy();
            known = tags.putIfAbsent(copy, copy);
            return known == null ? copy : known;
        }
    }
}
