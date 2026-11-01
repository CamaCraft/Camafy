package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The dragon fight waits through a frozen level tick (1.20.3's {@code ServerLevel.tick}). @since 0.1.57 */
@Mixin(EndDragonFight.class)
public abstract class EndDragonFightFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenDragonFight(CallbackInfo ci) {
        if (TickRates.inFrozenLevelTick()) ci.cancel();
    }
}
