package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ForceLedger;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;

/**
 * Valkyrien Skies 2.4.11 drains every force anyone applied to a physics ship this step (VMod's physgun, thrusters,
 * Camafy's own, VS's aerodynamics) from six queues into the rigid body here, right before the step is integrated.
 * Read first, for the contact governor's credit ({@code compat.vs.impl.ForceLedger}).
 *
 * <p>Only applied with VS 2.4.11 ({@code CamafyMixinPlugin}); a VS class, so nothing is remapped.
 */
@Mixin(targets = "org.valkyrienskies.core.impl.game.ships.PhysShipImpl", remap = false)
public abstract class PhysShipForceLedgerMixin {
    @Shadow(remap = false) @Final private ArrayDeque<Vector3dc> invForces;
    @Shadow(remap = false) @Final private ArrayDeque<Vector3dc> invTorques;
    @Shadow(remap = false) @Final private ArrayDeque<Vector3dc> rotForces;
    @Shadow(remap = false) @Final private ArrayDeque<Vector3dc> rotTorques;
    @Shadow(remap = false) @Final private ArrayDeque<Vector3dc> invPosForces;
    @Shadow(remap = false) @Final private ArrayDeque<Vector3dc> invPosPositions;

    @Inject(method = "applyQueuedForces", at = @At("HEAD"), remap = false)
    private void camafy$creditQueuedForces(CallbackInfo ci) {
        ForceLedger.record(this, invForces, invTorques, rotForces, rotTorques, invPosForces, invPosPositions);
    }
}
