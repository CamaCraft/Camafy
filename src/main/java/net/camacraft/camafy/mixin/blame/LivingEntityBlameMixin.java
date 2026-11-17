package net.camacraft.camafy.mixin.blame;

import net.camacraft.camafy.combat.blame.KillCredit;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Kill credit (patch {@code kill_credit}): a hazard's damage with no attacker goes on as the same damage blamed on the
 * player who made the hazard ({@link KillCredit#onHurt}), so the hit, the death and the kill are credited as a blow
 * of theirs. A {@code @ModifyVariable} of the source (they stack with other mods'), and a plain inject at the returns
 * to end the hit's knockback guard.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityBlameMixin {
    @ModifyVariable(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z", at = @At("HEAD"), argsOnly = true)
    private DamageSource camafy$blameHazard(DamageSource source) {
        return KillCredit.onHurt((LivingEntity) (Object) this, source);
    }

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z", at = @At("RETURN"))
    private void camafy$blameDone(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        KillCredit.hurtDone((LivingEntity) (Object) this);
    }
}
