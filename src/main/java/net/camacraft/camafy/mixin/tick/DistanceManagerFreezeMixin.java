package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.level.DistanceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * In a frozen chunk tick ({@link TickRates#inFrozenChunkTick()}): timed chunk tickets don't age out (1.20.3 skips
 * {@code purgeStaleTickets} then) and Forge's force-ticked chunks aren't ticked either.
 *
 * @since 0.1.57
 */
@Mixin(DistanceManager.class)
public abstract class DistanceManagerFreezeMixin {
    @Inject(method = "purgeStaleTickets", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenTicketAging(CallbackInfo ci) {
        if (TickRates.inFrozenChunkTick()) ci.cancel();
    }

    @Inject(method = "shouldForceTicks", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$frozenForcedTicks(long chunkPos, CallbackInfoReturnable<Boolean> cir) {
        if (TickRates.inFrozenChunkTick()) cir.setReturnValue(false);
    }
}
