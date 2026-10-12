package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipStandJudge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A move that ends in a horizontal collision: Valkyrien Skies 2.4.11 ends {@code Entity.move} early right where vanilla
 * sets the motion after the collision (its {@code redirectSetVelocity} cancels the rest), so the move's end, where
 * Camafy judges what VS wrote about the ship the body stands on ({@code EntityShipStandMixin}), is never reached. Here,
 * just before VS's handler at that point (priority 900), the stand is judged. A glider brushing a ship's slime wall was
 * left counted as standing on the hull: its client told the server it was on the ground and the glide ended. Applied
 * only with VS 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(value = Entity.class, priority = 900)
public abstract class EntityShipStandWallMixin {

    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(DDD)V"))
    private void camafy$judgeBeforeVsEndsTheMove(MoverType type, Vec3 movement, CallbackInfo ci) {
        if ((Object) this instanceof ShipStandJudge judge) judge.camafy$judgeStandNow();
    }
}
