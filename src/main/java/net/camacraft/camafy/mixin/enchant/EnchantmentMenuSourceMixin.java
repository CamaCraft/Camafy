package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantSource;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * The enchanting table's picks are the table's (0.1.109): {@code EnchantmentMenu.getEnchantmentList}, which vanilla's
 * table and Easy Magic's (through its accessor) both call, marks its thread's picks as {@link EnchantSource#TABLE}.
 */
@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentMenuSourceMixin {
    @Unique
    private static final ThreadLocal<EnchantSource> camafy$before = new ThreadLocal<>();

    @Inject(method = "getEnchantmentList", at = @At("HEAD"))
    private void camafy$tableStarts(ItemStack stack, int slot, int cost, CallbackInfoReturnable<List<EnchantmentInstance>> cir) {
        camafy$before.set(EnchantControl.enter(EnchantSource.TABLE));
    }

    @Inject(method = "getEnchantmentList", at = @At("RETURN"))
    private void camafy$tableEnds(ItemStack stack, int slot, int cost, CallbackInfoReturnable<List<EnchantmentInstance>> cir) {
        EnchantControl.leave(camafy$before.get());
        camafy$before.remove();
    }
}
