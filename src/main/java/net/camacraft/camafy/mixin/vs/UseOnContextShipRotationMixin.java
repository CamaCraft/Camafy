package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipPlacementRotation;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An item used on a Valkyrien Skies ship's block reads the player's yaw in the ship's frame (patch
 * {@code ship_placement_rotation}, {@link ShipPlacementRotation}): Vanilla Backport's cushions and Supplementaries' sign
 * posts and hat stands place by {@code getRotation()} on their own, outside VS's temporary turn of the player. Plain
 * Mixin; only with Valkyrien Skies ({@code CamafyMixinPlugin}).
 */
@Mixin(UseOnContext.class)
public abstract class UseOnContextShipRotationMixin {

    @Inject(method = "getRotation", at = @At("HEAD"), cancellable = true)
    private void camafy$shipRotation(CallbackInfoReturnable<Float> cir) {
        float yaw = ShipPlacementRotation.rotation((UseOnContext) (Object) this);
        if (!Float.isNaN(yaw)) cir.setReturnValue(yaw);
    }
}
