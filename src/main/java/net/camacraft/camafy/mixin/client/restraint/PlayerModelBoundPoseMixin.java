package net.camacraft.camafy.mixin.client.restraint;

import net.camacraft.camafy.client.restraint.BoundPose;
import net.camacraft.camafy.restraint.BoundPlayers;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A bound player's arms ({@link BoundPose}, 0.1.158): at the end of the model's pose, after the game's own and Player
 * Animator's. Plain Mixin, client only; nothing while nobody is bound; {@code -Dcamafy.boundPlayers=false} leaves it out.
 */
@Mixin(PlayerModel.class)
public abstract class PlayerModelBoundPoseMixin<T extends LivingEntity> {

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void camafy$boundHands(T entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                   float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (BoundPlayers.anyOnClient()) BoundPose.apply((PlayerModel<?>) (Object) this, entity);
    }
}
