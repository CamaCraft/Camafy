package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipyardHanging;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code vs_hanging_entities}: an item frame (glow frames included) on a turning ship is judged against the frames
 * beside it in the shipyard, not by the turned box Valkyrien Skies searches the world with ({@link ShipyardHanging}); a
 * row of frames popped off a ship at rolls and yaws that weren't right angles. Only a no for a frame in the shipyard is
 * asked again, and a frame whose block is gone still drops.
 */
@Mixin(ItemFrame.class)
public abstract class ItemFrameShipyardMixin {
    @Inject(method = "survives", at = @At("RETURN"), cancellable = true)
    private void camafy$survivesOnShip(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        if (ShipyardHanging.survivesInShipyard((ItemFrame) (Object) this)) cir.setReturnValue(true);
    }
}
