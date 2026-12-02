package net.camacraft.camafy.mixin.multiworld;

import net.camacraft.camafy.compat.multiworld.MultiworldWand;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code multiworld_wand_staff} ({@link MultiworldWand}): Multiworld's {@code WandEventHandler.isHoldingWand}
 * answers no for a player who may not make portals, so a wooden axe sets no portal corner and says nothing. Plain
 * Mixin, by name ({@code @Pseudo}); applied only with Multiworld and not with
 * {@code -Dcamafy.multiworldWandStaffOnly=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "me.isaiah.multiworld.portal.WandEventHandler", remap = false)
public abstract class MultiworldWandMixin {

    @Inject(method = "isHoldingWand(Lnet/minecraft/world/entity/player/Player;)Z", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$staffOnly(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (MultiworldWand.notAWand(player)) cir.setReturnValue(false);
    }
}
