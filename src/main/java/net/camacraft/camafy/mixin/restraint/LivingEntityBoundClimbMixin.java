package net.camacraft.camafy.mixin.restraint;

import net.camacraft.camafy.restraint.BoundPlayers;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A bound player can't climb ({@link BoundPlayers}, 0.1.158): the game lifts a body on a ladder, vine or scaffolding by
 * the upward speed this method hands back; for a bound player who may not climb (and whom no chain pulls up) none is
 * handed back, so they slide down it slowly, as the game lets anyone on a ladder do, without fall damage. Plain Mixin
 * (an inject, never a redirect); nothing while nobody is bound; {@code -Dcamafy.boundPlayers=false} leaves it out.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityBoundClimbMixin {

    @Inject(method = "handleRelativeFrictionAndCalculateMovement", at = @At("RETURN"), cancellable = true)
    private void camafy$boundNoClimb(Vec3 travel, float friction, CallbackInfoReturnable<Vec3> cir) {
        if (!BoundPlayers.anyBound()) return;
        if (!((Object) this instanceof Player player)) return;
        Vec3 v = cir.getReturnValue();
        if (v == null || v.y <= 0.0 || !player.onClimbable() || BoundPlayers.mayClimb(player)) return;
        cir.setReturnValue(new Vec3(v.x, 0.0, v.z));
    }
}
