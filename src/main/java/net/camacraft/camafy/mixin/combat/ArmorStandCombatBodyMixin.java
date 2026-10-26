package net.camacraft.camafy.mixin.combat;

import net.camacraft.camafy.combat.CombatBodies;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A logged-out player's body ({@link CombatBodies}) takes hits as the player would, instead of an armor stand's two punches
 * and its dropped gear. Only bodies; on the server.
 */
@Mixin(ArmorStand.class)
public abstract class ArmorStandCombatBodyMixin {
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void camafy$combatBody(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        ArmorStand self = (ArmorStand) (Object) this;
        if (!self.level().isClientSide && CombatBodies.isBody(self)) cir.setReturnValue(CombatBodies.hurt(self, source, amount));
    }
}
