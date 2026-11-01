package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.3's {@code ServerLevel.tick} skips {@code checkDespawn} for a frozen entity along with its tick: a mob far
 * from every player doesn't despawn while the game is frozen.
 *
 * @since 0.1.57
 */
@Mixin(Mob.class)
public abstract class MobFreezeMixin {
    @Inject(method = "checkDespawn", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenDespawn(CallbackInfo ci) {
        Mob self = (Mob) (Object) this;
        if (TickRates.of(self.level()).isEntityFrozen(self)) ci.cancel();
    }
}
