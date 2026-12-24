package net.camacraft.camafy.mixin.client.pingships;

import net.camacraft.camafy.client.compat.pingwheel.ShipPingsClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The player's own ping is about to go to the server: the point of the ship it hit goes ahead of it ({@link ShipPingsClient}). */
@Pseudo
@Mixin(targets = "nx.pingwheel.forge.platform.PlatformNetworkServiceImpl", remap = false)
public abstract class PlatformNetworkOwnPingMixin {
    @Inject(method = "sendToServer", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$pointOnTheShip(@Coerce Object packet, CallbackInfo ci) {
        ShipPingsClient.sending(packet);
    }
}
