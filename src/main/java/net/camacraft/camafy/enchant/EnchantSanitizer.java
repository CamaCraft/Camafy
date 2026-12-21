package net.camacraft.camafy.enchant;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The rules applied to one stack: one a source just made ({@link #forSource}), one a player already holds
 * ({@link #existing}) and an anvil's result against its left input ({@link #anvil}). Each returns the stack itself
 * when nothing changes, so callers can tell.
 *
 * @since 0.1.109
 */
public final class EnchantSanitizer {
    private EnchantSanitizer() {
    }

    private static boolean carries(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.ENCHANTED_BOOK) || stack.isEnchanted());
    }

    /**
     * A stack loot or a trade just made: every enchantment shut out of that source (or disabled) taken off, levels
     * lowered to their caps, and the later of two exclusive ones dropped. A book left with nothing gets another
     * enchantment the source may give (with a random source), else becomes a plain book.
     */
    public static ItemStack forSource(ItemStack stack, EnchantSource source, @Nullable RandomSource random) {
        if (!EnchantControl.active() || !carries(stack)) return stack;
        Map<Enchantment, Integer> map = EnchantmentHelper.getEnchantments(stack);
        if (map.isEmpty()) return stack;
        LinkedHashMap<Enchantment, Integer> kept = new LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> e : map.entrySet()) {
            Enchantment ench = e.getKey();
            if (!EnchantControl.allowed(ench, source)) {
                changed = true;
                continue;
            }
            int level = e.getValue();
            int cap = EnchantControl.cap(ench);
            if (level > cap) {
                level = cap;
                changed = true;
            }
            if (clashes(kept, ench)) {
                changed = true;
                continue;
            }
            kept.put(ench, level);
        }
        if (!changed) return stack;
        boolean book = stack.is(Items.ENCHANTED_BOOK);
        if (book && kept.isEmpty()) {
            Enchantment pick = random == null ? null : pick(source, random);
            if (pick == null) return plainBook(stack);
            kept.put(pick, 1 + random.nextInt(Math.max(1, EnchantControl.cap(pick)))); // a mod's enchantment may claim max level 0
        }
        ItemStack out = stack.copy();
        write(kept, out);
        return out;
    }

    /** A loot roll as Forge hands it back (every stack held to the rules for loot, in place); nothing while no rule is in force. */
    public static void holdLoot(@Nullable List<ItemStack> generated, RandomSource random) {
        if (generated == null || generated.isEmpty() || !EnchantControl.active()) return;
        for (int i = 0; i < generated.size(); i++) {
            ItemStack stack = generated.get(i);
            ItemStack fixed = forSource(stack, EnchantSource.LOOT, random);
            if (fixed != stack) generated.set(i, fixed);
        }
    }

    /**
     * A stack a player holds: a disabled enchantment taken off and a level above a {@code max_level} rule that lowers
     * its maximum lowered to the rule's (nothing else: an enchantment its own mod's gear carries keeps it even when no
     * source gives it, and since 0.1.158 a level above the enchantment's own maximum that no rule lowers stays, as
     * {@code /enchant} sets up to 255). A book left with nothing becomes a plain book.
     */
    public static ItemStack existing(ItemStack stack) {
        if (!EnchantControl.active() || !EnchantControl.rules().removeFromExisting || !carries(stack)) return stack;
        Map<Enchantment, Integer> map = EnchantmentHelper.getEnchantments(stack);
        if (map.isEmpty()) return stack;
        LinkedHashMap<Enchantment, Integer> kept = new LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> e : map.entrySet()) {
            if (EnchantControl.disabled(e.getKey())) {
                changed = true;
                continue;
            }
            int cap = EnchantControl.ruleCap(e.getKey());
            if (cap > 0 && e.getValue() > cap) {
                changed = true;
                kept.put(e.getKey(), cap);
            } else {
                kept.put(e.getKey(), e.getValue());
            }
        }
        if (!changed) return stack;
        if (stack.is(Items.ENCHANTED_BOOK) && kept.isEmpty()) return plainBook(stack);
        ItemStack out = stack.copy();
        write(kept, out);
        return out;
    }

    /**
     * An anvil's result as its menu sets it: what the combination added or raised (compared with the left input) is
     * held to the rules: an enchantment shut out of the anvil or disabled is not added, a level stops at its cap, and
     * one exclusive with an enchantment already there is not added. What the left item had stays as it was. A result
     * that then adds nothing to the left item (no enchantment, repair or name) is no result.
     */
    public static ItemStack anvil(ItemStack left, ItemStack right, ItemStack result) {
        if (!EnchantControl.active() || result.isEmpty() || !carries(result)) return result;
        Map<Enchantment, Integer> before = left.isEmpty() ? Map.of() : EnchantmentHelper.getEnchantments(left);
        Map<Enchantment, Integer> after = EnchantmentHelper.getEnchantments(result);
        LinkedHashMap<Enchantment, Integer> kept = new LinkedHashMap<>();
        List<Map.Entry<Enchantment, Integer>> added = new ArrayList<>();
        for (Map.Entry<Enchantment, Integer> e : after.entrySet()) {
            if (e.getValue() <= before.getOrDefault(e.getKey(), 0)) kept.put(e.getKey(), e.getValue());
            else added.add(e);
        }
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> e : added) {
            Enchantment ench = e.getKey();
            int had = before.getOrDefault(ench, 0);
            int level = e.getValue();
            if (!EnchantControl.allowed(ench, EnchantSource.ANVIL)) level = had;
            else if (level > EnchantControl.cap(ench)) level = Math.max(had, EnchantControl.cap(ench));
            if (level > had && had == 0 && clashes(kept, ench)) level = 0;
            if (level != e.getValue()) changed = true;
            if (level > 0) kept.put(ench, level);
        }
        if (!changed) return result;
        ItemStack out = result.copy();
        write(kept, out);
        if (!left.isEmpty() && sameIgnoringRepairCost(left, out)) return ItemStack.EMPTY;
        return out;
    }

    /**
     * Writes exactly these enchantments onto the stack. Vanilla's {@code EnchantmentHelper.setEnchantments} adds to an
     * enchanted book's stored list instead of replacing it (and never lowers a level there), so a book's list is cleared
     * first.
     */
    public static void write(Map<Enchantment, Integer> enchantments, ItemStack stack) {
        if (stack.is(Items.ENCHANTED_BOOK)) stack.removeTagKey(net.minecraft.world.item.EnchantedBookItem.TAG_STORED_ENCHANTMENTS);
        EnchantmentHelper.setEnchantments(enchantments, stack);
    }

    private static boolean clashes(Map<Enchantment, Integer> present, Enchantment candidate) {
        for (Enchantment other : present.keySet()) if (EnchantControl.exclusive(other, candidate)) return true;
        return false;
    }

    /** A random enchantment the source may give as a book (trades: tradeable ones; otherwise discoverable ones). */
    private static @Nullable Enchantment pick(EnchantSource source, RandomSource random) {
        List<Enchantment> options = new ArrayList<>();
        for (Enchantment e : BuiltInRegistries.ENCHANTMENT) {
            if (!EnchantControl.allowed(e, source) || !e.isAllowedOnBooks()) continue;
            if (source == EnchantSource.TRADES ? !e.isTradeable() : !e.isDiscoverable()) continue;
            options.add(e);
        }
        return options.isEmpty() ? null : options.get(random.nextInt(options.size()));
    }

    private static ItemStack plainBook(ItemStack stack) {
        ItemStack book = new ItemStack(Items.BOOK, stack.getCount());
        if (stack.hasCustomHoverName()) book.setHoverName(stack.getHoverName());
        return book;
    }

    private static boolean sameIgnoringRepairCost(ItemStack a, ItemStack b) {
        ItemStack x = a.copy();
        ItemStack y = b.copy();
        for (ItemStack s : new ItemStack[] {x, y}) {
            CompoundTag tag = s.getTag();
            if (tag != null) {
                tag.remove("RepairCost");
                if (tag.isEmpty()) s.setTag(null);
            }
        }
        return ItemStack.matches(x, y);
    }
}
