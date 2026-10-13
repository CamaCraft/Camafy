package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ResentShips;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.valkyrienskies.core.api.events.ShipUnloadEventClient;

/**
 * Valkyrien Skies 2.4.11's client listener for a ship unloading (the lambda {@code init$lambda$17} of
 * {@code ValkyrienSkiesMod}, that build's name for it): it drops every chunk of the ship's claim from the client's chunk
 * cache and forgets the ship as known. When {@link ResentShips} swaps a resent ship's old copy for the new one in the
 * same dimension the chunks are the new copy's too and stay ({@link ResentShips#keepsChunksOf}). VS's own class, by its
 * own names; applied only with VS 2.4.11 ({@code CamafyMixinPlugin}), and nothing happens if the name ever moves.
 */
@Mixin(targets = "org.valkyrienskies.mod.common.ValkyrienSkiesMod", remap = false)
public abstract class ShipUnloadKeepChunksMixin {

    @Inject(method = "init$lambda$17", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$keepChunksOfAReplacedShip(ShipUnloadEventClient event, CallbackInfoReturnable<Object> cir) {
        if (event != null && ResentShips.keepsChunksOf(event.getShip().getId())) cir.setReturnValue(ResentShips.unit());
    }
}
