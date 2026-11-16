package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantSource;
import net.minecraft.util.random.Weight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * The enchantment rules in every random pick (0.1.109): {@code EnchantmentHelper.getAvailableEnchantmentResults} is
 * where the table, an enchanted-tool trade, a loot table's "enchant with levels" and a mob's spawn gear choose from.
 * Its candidates lose what the pick's source may not give ({@code EnchantControl.source()}: the table, trades, else
 * loot) and what is disabled, a level stops at its cap, and a rule's weight replaces the rarity's. An injection at the
 * return; the list is given back changed only when a rule applied.
 */
@Mixin(EnchantmentHelper.class)
public abstract class EnchantmentHelperAvailableMixin {
    @Inject(method = "getAvailableEnchantmentResults", at = @At("RETURN"), cancellable = true)
    private static void camafy$rules(int level, ItemStack stack, boolean treasure, CallbackInfoReturnable<List<EnchantmentInstance>> cir) {
        if (!EnchantControl.active()) return;
        List<EnchantmentInstance> list = cir.getReturnValue();
        if (list == null || list.isEmpty()) return;
        EnchantSource source = EnchantControl.source();
        List<EnchantmentInstance> out = new ArrayList<>(list.size());
        boolean changed = false;
        for (EnchantmentInstance inst : list) {
            Enchantment e = inst.enchantment;
            if (!EnchantControl.allowed(e, source)) {
                changed = true;
                continue;
            }
            int cap = EnchantControl.cap(e);
            int weight = EnchantControl.weight(e);
            if (inst.level > cap || weight > 0) {
                EnchantmentInstance repl = new EnchantmentInstance(e, Math.min(inst.level, cap));
                if (weight > 0) ((WeightedEntryAccessor) repl).camafy$setWeight(Weight.of(weight));
                out.add(repl);
                changed = true;
            } else {
                out.add(inst);
            }
        }
        if (changed) cir.setReturnValue(out);
    }
}
