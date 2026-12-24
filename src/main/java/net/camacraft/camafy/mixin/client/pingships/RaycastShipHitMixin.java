package net.camacraft.camafy.mixin.client.pingships;

import net.camacraft.camafy.client.compat.pingwheel.ShipPingsClient;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What Ping Wheel's look for the pinged place hit: its packet keeps the place alone, not the block ({@link ShipPingsClient}). */
@Pseudo
@Mixin(targets = "nx.pingwheel.common.math.Raycast", remap = false)
public abstract class RaycastShipHitMixin {
    @Inject(method = "traceDirectional", at = @At("RETURN"), remap = false, require = 0)
    private static void camafy$hit(CallbackInfoReturnable<HitResult> cir) {
        ShipPingsClient.traced(cir.getReturnValue());
    }
}
