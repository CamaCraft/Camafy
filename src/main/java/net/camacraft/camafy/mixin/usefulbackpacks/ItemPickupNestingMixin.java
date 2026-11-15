package net.camacraft.camafy.mixin.usefulbackpacks;

import net.camacraft.camafy.compat.usefulbackpacks.BackpackNesting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An item picked up into a backpack (an open one, or an auto-pickup backpack) is left to vanilla when it is a container
 * item holding a backpack ({@link BackpackNesting}, 0.1.106). Plain Mixin, by name ({@code @Pseudo}); applied only with
 * Useful Backpacks and not with {@code -Dcamafy.backpackNesting=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "info.u_team.useful_backpacks.event.ItemPickupCommonEventHandler", remap = false)
public abstract class ItemPickupNestingMixin {

    @Inject(method = "insertInBackpacks", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$notIntoABackpack(ServerPlayer player, ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (BackpackNesting.holdsBackpack(stack) && BackpackNesting.backpacksRefused()) cir.setReturnValue(stack);
    }
}
