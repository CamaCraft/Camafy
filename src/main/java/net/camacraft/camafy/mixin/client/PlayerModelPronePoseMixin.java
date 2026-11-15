package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.render.PronePose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player lying on land looks and aims along their view ({@link PronePose}, 0.1.106): at the end of the model's pose,
 * after the game's own and after Player Animator's parts (it sets them before the model's first {@code copyFrom}).
 * Plain Mixin, client only; {@code -Dcamafy.proneLooksAlongTheView=false} leaves it out.
 */
@Mixin(PlayerModel.class)
public abstract class PlayerModelPronePoseMixin<T extends LivingEntity> {

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void camafy$proneLooksAlongTheView(T entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                               float netHeadYaw, float headPitch, CallbackInfo ci) {
        PronePose.apply((PlayerModel<?>) (Object) this, entity, netHeadYaw, headPitch);
    }
}
