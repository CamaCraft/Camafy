package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.AnvilResultHolder;
import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantSanitizer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The enchantment rules at the anvil (0.1.109): the result an anvil's menu sets (vanilla's {@code createResult}, Easy
 * Anvils' own, a rename) is held to them as it is set ({@link EnchantSanitizer#anvil}, against the left input), on the
 * server and on a client's preview alike. Only a container an anvil marked is touched. A {@code @ModifyVariable} on
 * {@code setItem}'s stack (stacks with other mods').
 */
@Mixin(ResultContainer.class)
public abstract class ResultContainerAnvilMixin implements AnvilResultHolder {
    @Unique
    private @Nullable AnvilMenu camafy$anvil;

    @Override
    public void camafy$setAnvil(@Nullable AnvilMenu anvil) {
        camafy$anvil = anvil;
    }

    @Override
    public @Nullable AnvilMenu camafy$anvil() {
        return camafy$anvil;
    }

    @ModifyVariable(method = "setItem", at = @At("HEAD"), argsOnly = true)
    private ItemStack camafy$anvilRules(ItemStack stack) {
        AnvilMenu anvil = camafy$anvil;
        if (anvil == null || stack == null || stack.isEmpty() || !EnchantControl.active()) return stack;
        Container in = ((ItemCombinerMenuAccessor) anvil).camafy$inputSlots();
        return EnchantSanitizer.anvil(in.getItem(0), in.getItem(1), stack);
    }
}
