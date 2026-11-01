package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Scheduled block and fluid ticks wait through a frozen level tick (1.20.3's {@code ServerLevel.tick}). @since 0.1.57 */
@Mixin(LevelTicks.class)
public abstract class LevelTicksFreezeMixin {
    @Inject(method = "tick(JILjava/util/function/BiConsumer;)V", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenScheduledTicks(CallbackInfo ci) {
        if (TickRates.inFrozenLevelTick()) ci.cancel();
    }
}
