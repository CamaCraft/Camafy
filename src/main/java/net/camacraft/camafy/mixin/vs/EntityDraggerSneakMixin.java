package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipStandJudge;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.mod.common.util.EntityDragger;

/**
 * Valkyrien Skies 2.4.11 shortens the step of a sneaking player that would lead over a ship's edge, and stretches what is
 * left of it to its length. Where nothing is left (the edge takes all of the step, or the player doesn't move at all, as in
 * the first tick after getting up) that is a division by zero: the game takes the step for a blocked one, and the ship lets
 * go of the player.
 */
@Mixin(value = EntityDragger.class, remap = false)
public abstract class EntityDraggerSneakMixin {
    /**
     * A client that says which ship it is aboard has kept its player on it. Its step holds the ship's whole way as well here,
     * and the server would look for the edge every few centimeters of that.
     */
    @Inject(method = "backOff", at = @At("HEAD"), cancellable = true, remap = false)
    private static void camafy$itsClientHas(Vec3 step, Ship ship, Player player, Level level, CallbackInfoReturnable<Vec3> cir) {
        if (!level.isClientSide && player instanceof ShipStandJudge judge && judge.camafy$movesSinceWord() != ShipStandJudge.NO_WORD) cir.setReturnValue(step);
    }

    @Inject(method = "backOff", at = @At("RETURN"), cancellable = true, remap = false)
    private static void camafy$noStepIsNoStep(Vec3 step, Ship ship, Player player, Level level, CallbackInfoReturnable<Vec3> cir) {
        Vec3 left = cir.getReturnValue();
        if (left != null && Double.isNaN(left.lengthSqr())) cir.setReturnValue(Vec3.ZERO);
    }
}
