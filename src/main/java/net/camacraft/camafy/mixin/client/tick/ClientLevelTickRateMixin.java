package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.tick.TickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.3's client level: it carries its own {@link TickRateManager}, fed by the server over {@code camafy:tick}; its
 * day stands still and no entity but players and what they ride ticks while the game doesn't run normally.
 *
 * @since 0.1.57
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelTickRateMixin implements TickRates.Holder {
    @Unique
    private TickRateManager camafy$tickRateManager;

    @Override
    public TickRateManager camafy$tickRateManager() {
        TickRateManager manager = camafy$tickRateManager;
        if (manager == null) camafy$tickRateManager = manager = new TickRateManager();
        return manager;
    }

    @Inject(method = "tickTime", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenTime(CallbackInfo ci) {
        if (!camafy$tickRateManager().runsNormally()) ci.cancel();
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenEntity(Entity entity, CallbackInfo ci) {
        if (camafy$tickRateManager().isEntityFrozen(entity)) ci.cancel();
    }
}
