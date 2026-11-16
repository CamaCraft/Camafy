package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.EnchantControl;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Exclusive groups of the enchantment rules (0.1.109): two enchantments of one group are not compatible. {@code
 * Enchantment.isCompatibleWith} is final in vanilla, so every table, anvil and loot pick of every mod asks it, Easy
 * Anvils' too. A HEAD injection that only ever answers false, and only for a group's members.
 */
@Mixin(Enchantment.class)
public abstract class EnchantmentCompatibilityMixin {
    @Inject(method = "isCompatibleWith", at = @At("HEAD"), cancellable = true)
    private void camafy$exclusiveGroups(Enchantment other, CallbackInfoReturnable<Boolean> cir) {
        if (other != null && EnchantControl.exclusive((Enchantment) (Object) this, other)) cir.setReturnValue(false);
    }
}
