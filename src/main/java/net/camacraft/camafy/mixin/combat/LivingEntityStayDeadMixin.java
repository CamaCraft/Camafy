package net.camacraft.camafy.mixin.combat;

import net.camacraft.camafy.combat.CombatBodies;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player who came back dead (their combat body was killed) stays dead until they respawn: The Aether restores the
 * health it saved at logout two ticks after a login ({@code AetherPlayerCapability.handleSavedHealth}), which brought
 * them back to life where they died, with their own dropped loot at their feet.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityStayDeadMixin {
    @Inject(method = "setHealth", at = @At("HEAD"), cancellable = true)
    private void camafy$stayDead(float health, CallbackInfo ci) {
        if (health > 0 && CombatBodies.staysDead((LivingEntity) (Object) this)) ci.cancel();
    }
}
