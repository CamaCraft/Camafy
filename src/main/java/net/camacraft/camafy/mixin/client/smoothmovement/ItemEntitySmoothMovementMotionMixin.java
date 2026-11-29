package net.camacraft.camafy.mixin.client.smoothmovement;

import net.camacraft.camafy.compat.smoothmovement.SmoothMovementItems;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An item under a turned gravity takes the server's velocity in its own frame with Smooth Movement (0.1.134, patch
 * {@code smooth_movement_item_gravity}; the cause is in {@link SmoothMovementItems}): the head of the
 * {@code lerpMotion} Smooth Movement's client mixin gives {@code ItemEntity} (the game's own class has none; every
 * mixin's methods are merged before any injection is made, so the method is there by then). By its runtime name, not
 * remapped; {@code require = 0}: a build of Smooth Movement without that method leaves nothing to do. Plain Mixin,
 * Smooth Movement 3.x only (gated in {@code CamafyMixinPlugin}).
 */
@Mixin(ItemEntity.class)
public abstract class ItemEntitySmoothMovementMotionMixin {
    @Inject(method = "m_6001_(DDD)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$worldVelocityUnderTurnedGravity(double x, double y, double z, CallbackInfo ci) {
        if (SmoothMovementItems.takeMotion((ItemEntity) (Object) this, x, y, z)) ci.cancel();
    }
}
