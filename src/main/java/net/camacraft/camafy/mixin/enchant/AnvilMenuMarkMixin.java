package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.AnvilResultHolder;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells an anvil's result container which anvil it is (0.1.109), so {@code ResultContainerAnvilMixin} can hold every
 * result the anvil sets to the enchantment rules. Easy Anvils' menus are {@code AnvilMenu}s and pass through here.
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMarkMixin {
    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("TAIL"))
    private void camafy$markResult(int id, Inventory inventory, ContainerLevelAccess access, CallbackInfo ci) {
        Object result = ((ItemCombinerMenuAccessor) this).camafy$resultSlots();
        if (result instanceof AnvilResultHolder holder) holder.camafy$setAnvil((AnvilMenu) (Object) this);
    }
}
