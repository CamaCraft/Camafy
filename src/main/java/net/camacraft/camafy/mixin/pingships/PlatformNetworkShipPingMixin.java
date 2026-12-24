package net.camacraft.camafy.mixin.pingships;

import net.camacraft.camafy.compat.pingwheel.ShipPings;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every ping a server sends a player goes through this method, by Ping Wheel's own rules or by Camafy's: the point of the
 * ship it is on goes ahead of it ({@link ShipPings}). By name, optional, only with Ping Wheel.
 */
@Pseudo
@Mixin(targets = "nx.pingwheel.forge.platform.PlatformNetworkServiceImpl", remap = false)
public abstract class PlatformNetworkShipPingMixin {
    @Inject(method = "sendToClient", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$pointOnTheShip(@Coerce Object packet, ServerPlayer player, CallbackInfo ci) {
        ShipPings.sending(packet, player);
    }
}
