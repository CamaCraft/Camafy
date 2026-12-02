package net.camacraft.camafy.mixin.throwingdisc;

import net.camacraft.camafy.compat.throwingdisc.ThrowingDiscs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A disc of Lloyd's Throwing Disc that the pack made in another material enchants and repairs as that material
 * (0.1.139, patch {@code throwing_disc_materials}, {@link ThrowingDiscs}): the disc mod answers both from its own tier
 * (and repairs a disc with its tier's item as well as the tool tier's). A disc without a material is left to the disc
 * mod. Plain Mixin, by name ({@code @Pseudo}), the disc mod 1.0.x only ({@code CamafyMixinPlugin}); the two methods are
 * overrides of the game's, named as they are in a built game.
 */
@Pseudo
@Mixin(targets = "dev.lloy9d.throwingdisc.item.ThrowingDiscItem", remap = false)
public abstract class ThrowingDiscItemMixin {

    // Item.getEnchantmentValue
    @Inject(method = "m_6473_()I", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$materialEnchantability(CallbackInfoReturnable<Integer> cir) {
        ThrowingDiscs.Material material = ThrowingDiscs.of((Item) (Object) this);
        if (material != null) cir.setReturnValue(material.enchantability());
    }

    // Item.isValidRepairItem
    @Inject(method = "m_6832_(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"),
            cancellable = true, remap = false, require = 0)
    private void camafy$materialRepair(ItemStack stack, ItemStack candidate, CallbackInfoReturnable<Boolean> cir) {
        ThrowingDiscs.Material material = ThrowingDiscs.of((Item) (Object) this);
        if (material != null) cir.setReturnValue(candidate.is(material.repair()));
    }
}
