package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ContactGovernor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.internal.ShipTeleportData;

/**
 * Valkyrien Skies 2.4.11's server ship world (as {@link ServerShipWorldDimensionsMixin}): the velocity a teleport gives a
 * ship is told to the contact governor, which otherwise takes it for a contact's work and takes it back
 * ({@link ContactGovernor#commanded}).
 */
@Mixin(targets = "org.valkyrienskies.core.impl.shadow.Et", remap = false)
public abstract class ShipTeleportSpeedMixin {
    @Inject(method = "teleportShip", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$commandedSpeed(ServerShip ship, ShipTeleportData data, CallbackInfo ci) {
        if (ship != null && data != null) ContactGovernor.commanded(ship.getId(), data.getNewVel());
    }
}
