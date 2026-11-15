package net.camacraft.camafy.mixin.usefulbackpacks;

import net.camacraft.camafy.compat.usefulbackpacks.BackpackNesting;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A container item holding a backpack does not go into a backpack's slot ({@link BackpackNesting}, 0.1.106), while
 * Useful Backpacks' own rule refuses a backpack there. Plain Mixin, by name ({@code @Pseudo}); applied only with Useful
 * Backpacks and not with {@code -Dcamafy.backpackNesting=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "info.u_team.useful_backpacks.menu.slot.BackpackSlot", remap = false)
public abstract class BackpackSlotNestingMixin {

    // Slot.mayPlace by its production name: the class is found by name, so the annotation processor cannot map it
    @Inject(method = "m_5857_(Lnet/minecraft/world/item/ItemStack;)Z", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void camafy$noBackpackInsideAnother(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && BackpackNesting.holdsBackpack(stack) && BackpackNesting.backpacksRefused()) cir.setReturnValue(false);
    }
}
