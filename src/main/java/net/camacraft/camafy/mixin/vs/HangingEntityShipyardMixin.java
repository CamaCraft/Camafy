package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipyardHanging;
import net.minecraft.world.entity.decoration.HangingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code vs_hanging_entities}: a painting (or any hanging entity without a {@code survives} of its own) on a turning
 * ship is judged against its neighbours in the shipyard, not by the turned box Valkyrien Skies searches the world with
 * ({@link ShipyardHanging}). Only a no for an entity in the shipyard is asked again.
 */
@Mixin(HangingEntity.class)
public abstract class HangingEntityShipyardMixin {
    @Inject(method = "survives", at = @At("RETURN"), cancellable = true)
    private void camafy$survivesOnShip(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        if (ShipyardHanging.survivesInShipyard((HangingEntity) (Object) this)) cir.setReturnValue(true);
    }
}
