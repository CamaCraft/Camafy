package net.camacraft.camafy.mixin.client.pingships;

import net.camacraft.camafy.client.compat.pingwheel.ShipPingsClient;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A ping on a ship is put where its point of the ship is, before Ping Wheel works out its place on the screen ({@link ShipPingsClient}). */
@Pseudo
@Mixin(targets = "nx.pingwheel.common.core.PingView", remap = false)
public abstract class PingViewShipMixin {
    /** The place the ping came with, which says which ping it is. */
    @Unique
    private Vec3 camafy$asSent;

    @Inject(method = "update", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$withTheShip(CallbackInfo ci) {
        if (camafy$asSent == null) camafy$asSent = ShipPingsClient.placeOf(this);
        if (camafy$asSent != null) ShipPingsClient.frame(this, camafy$asSent);
    }
}
