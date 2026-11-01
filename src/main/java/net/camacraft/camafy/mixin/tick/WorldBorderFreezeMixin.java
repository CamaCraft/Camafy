package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The world border doesn't tick through a frozen level tick (1.20.3's {@code ServerLevel.tick}; the client's border always ticks). @since 0.1.57 */
@Mixin(WorldBorder.class)
public abstract class WorldBorderFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenBorder(CallbackInfo ci) {
        if (TickRates.inFrozenLevelTick()) ci.cancel();
    }
}
