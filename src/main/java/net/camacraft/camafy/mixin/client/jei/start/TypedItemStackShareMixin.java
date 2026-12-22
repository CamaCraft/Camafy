package net.camacraft.camafy.mixin.client.jei.start;

import net.camacraft.camafy.client.compat.jei.start.JeiStartScope;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JEI's item ingredients share equal tags, and take their items from a small table, while JEI starts. */
@Pseudo
@Mixin(targets = "mezz.jei.common.ingredients.itemStacks.TypedItemStack", remap = false)
public abstract class TypedItemStackShareMixin {
    @Shadow(remap = false)
    protected abstract ItemStack createItemStackUncached();

    @Inject(method = "copyTag", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$shareTag(CompoundTag tag, CallbackInfoReturnable<CompoundTag> cir) {
        if (tag == null) return;
        CompoundTag kept = JeiStartScope.kept(tag);
        if (kept != null) cir.setReturnValue(kept);
    }

    @Inject(method = "getIngredient()Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$fromTheTable(CallbackInfoReturnable<ItemStack> cir) {
        ItemStack stack = JeiStartScope.stack(this, this::createItemStackUncached);
        if (stack != null) cir.setReturnValue(stack);
    }
}
