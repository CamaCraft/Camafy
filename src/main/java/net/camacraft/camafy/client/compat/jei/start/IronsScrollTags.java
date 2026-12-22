package net.camacraft.camafy.client.compat.jei.start;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/**
 * Iron's Spells' arcane anvil recipes for JEI (patch {@code jei_faster_start}): for each imbueable item every spell at
 * every level is written onto a scroll and onto the item, through a codec each time. What is written depends on the
 * spell and the level alone, so while JEI starts it is worked out once and put on the rest.
 */
public final class IronsScrollTags {
    private static final String KEY = "irons_spellbooks:spell_container";

    private IronsScrollTags() {
    }

    private record Spell(Object spell, int level) {
    }

    /** Puts the spell on the item if it is known; false: Iron's writes it itself ({@link #learn} afterwards). */
    public static boolean write(Object spell, int level, ItemStack stack) {
        Map<Object, Object> values = JeiStartScope.values();
        if (values == null || !(values.get(new Spell(spell, level)) instanceof Tag tag)) return false;
        stack.getOrCreateTag().put(KEY, tag);
        return true;
    }

    public static void learn(Object spell, int level, ItemStack stack) {
        Map<Object, Object> values = JeiStartScope.values();
        CompoundTag tag = stack.getTag();
        if (values == null || tag == null) return;
        Tag written = tag.get(KEY);
        if (written != null) values.put(new Spell(spell, level), written.copy());
    }
}
