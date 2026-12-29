package net.camacraft.camafy.mixin.smoothmovement;

import net.camacraft.camafy.compat.smoothmovement.SmoothMovementPull;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Smooth Movement's added time pulls a body only as much as the world does (0.1.170, patch {@code smooth_movement_pull};
 * the cause is in {@link SmoothMovementPull}). The second hook goes into a method Smooth Movement's own mixin adds to
 * the class, which takes a priority above that mixin's 2000. Plain Mixin; Smooth Movement 3.x only (gated in
 * {@code CamafyMixinPlugin}); {@code require = 0}, so a build without the places leaves the hooks out.
 */
@Mixin(value = LivingEntity.class, priority = 2100)
public abstract class LivingEntityStretchedPullMixin {
    @ModifyVariable(method = "travel", ordinal = 0, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private double camafy$noPullWithoutGravity(double pull) {
        return SmoothMovementPull.of((LivingEntity) (Object) this, pull);
    }

    @ModifyVariable(method = "smoothmovement$adjustDeltaMovement", at = @At("HEAD"), argsOnly = true, ordinal = 1, remap = false, require = 0)
    private Vec3 camafy$liftInTheAddedTime(Vec3 gain, Vec3 movement, Vec3 sameGain, double horizontalDrag, double verticalDrag) {
        return SmoothMovementPull.lifted((LivingEntity) (Object) this, gain, verticalDrag);
    }
}
