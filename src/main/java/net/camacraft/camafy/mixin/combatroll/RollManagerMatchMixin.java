package net.camacraft.camafy.mixin.combatroll;

import net.camacraft.camafy.compat.combatroll.CombatRolls;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No roll is available to a client the server refuses Combat Roll's roll ({@link CombatRolls}): Combat Roll 1.3's client
 * asks {@code RollManager.isRollAvailable(Player)} before every roll it makes. Plain Mixin, by name ({@code @Pseudo}),
 * optional; applied only with Combat Roll and not with {@code -Dcamafy.combatRollRules=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.combatroll.internals.RollManager", remap = false)
public abstract class RollManagerMatchMixin {

    @Inject(method = "isRollAvailable", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$refused(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (CombatRolls.refusedHere()) cir.setReturnValue(false);
    }
}
