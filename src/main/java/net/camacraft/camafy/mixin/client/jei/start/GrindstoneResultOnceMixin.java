package net.camacraft.camafy.mixin.client.jei.start;

import net.camacraft.camafy.client.compat.jei.start.JeiGrindstone;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JEI's own grindstone menu works out its result once per recipe ({@link JeiGrindstone}). */
@Pseudo
@Mixin(targets = "mezz.jei.forge.platform.RecipeHelper", remap = false)
public abstract class GrindstoneResultOnceMixin {
    @Inject(method = "getGrindstoneResult", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$filling(GrindstoneMenu menu, ItemStack top, ItemStack bottom, CallbackInfoReturnable<ItemStack> cir) {
        JeiGrindstone.filling(menu);
    }

    // m_39593_ is GrindstoneMenu.createResult; JEI's jar holds the game's runtime names
    @Inject(method = "getGrindstoneResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/GrindstoneMenu;m_39593_()V", remap = false), remap = false, require = 0)
    private void camafy$filled(GrindstoneMenu menu, ItemStack top, ItemStack bottom, CallbackInfoReturnable<ItemStack> cir) {
        JeiGrindstone.filled();
    }
}
