package net.camacraft.camafy.mixin.itemstats;

import net.camacraft.camafy.itemstats.ItemStatHooks;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.extensions.IForgeItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * An item's durability and enchantability as the item stat rules have them (0.1.134, patch {@code item_stats};
 * {@link ItemStatHooks}). These are read for every stack all the time (durability bars, inventory syncs, anvils), so
 * nothing here allocates: {@code ItemStack.getMaxDamage} and {@code getDamageValue} are one call each to the item's own
 * stack-sensitive Forge method ({@code Item.getMaxDamage(ItemStack)}, {@code Item.getDamage(ItemStack)}), and that call
 * is redirected to the same call with the rule applied to its answer (an {@code @Inject} would make a callback object
 * per call); Forge's {@code getEnchantmentValue}, an interface default {@code ItemStack} gets an override of here, asks
 * the item as Forge's default does. With no rule naming durability or enchantability each reads one array slot.
 * Plain Mixin; the redirects at priority 900 with {@code require = 0}: another mod's redirect of the same call has the
 * higher priority, so Mixin keeps it and leaves these out (it logs so). Left out while the patch is off ({@code CamafyMixinPlugin}).
 * Mining speed and level go through Forge's {@code BreakSpeed} and {@code HarvestCheck} events instead.
 */
@Mixin(value = ItemStack.class, priority = 900)
public abstract class ItemStackStatsMixin implements IForgeItemStack {

    @Redirect(method = "getMaxDamage()I",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/Item;getMaxDamage(Lnet/minecraft/world/item/ItemStack;)I", remap = false),
            require = 0)
    private int camafy$tunedMaxDamage(Item item, ItemStack stack) {
        return ItemStatHooks.maxDamage(stack, item.getMaxDamage(stack));
    }

    @Redirect(method = "getDamageValue()I",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/Item;getDamage(Lnet/minecraft/world/item/ItemStack;)I", remap = false),
            require = 0)
    private int camafy$wearUnderTunedMax(Item item, ItemStack stack) {
        return ItemStatHooks.damageValue(stack, item.getDamage(stack));
    }

    @Override
    public int getEnchantmentValue() {
        // Forge's default asked directly: an IForgeItemStack.super call merged into ItemStack is an interface method
        // reference against a class, which the JVM refuses ("must be Methodref constant") at the first enchanting
        ItemStack self = (ItemStack) (Object) this;
        return ItemStatHooks.enchantability(self, self.getItem().getEnchantmentValue(self));
    }
}
