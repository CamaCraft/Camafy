package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.3's {@code ServerPlayer.pushEntities}: a player on the server pushes no entity while the game doesn't run
 * normally (the entities it would push stand still).
 *
 * @since 0.1.57
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityFreezeMixin {
    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenPlayerPush(CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer player && !TickRates.of(player.level()).runsNormally()) ci.cancel();
    }
}
