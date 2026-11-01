package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.world.entity.raid.Raids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raids wait through a frozen level tick (1.20.3's {@code ServerLevel.tick}). @since 0.1.57 */
@Mixin(Raids.class)
public abstract class RaidsFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenRaids(CallbackInfo ci) {
        if (TickRates.inFrozenLevelTick()) ci.cancel();
    }
}
