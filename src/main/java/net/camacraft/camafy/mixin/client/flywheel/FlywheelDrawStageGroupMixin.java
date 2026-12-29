package net.camacraft.camafy.mixin.client.flywheel;

import dev.engine_room.flywheel.api.instance.InstanceType;
import net.camacraft.camafy.client.render.FlywheelDrawStages;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Flywheel's indirect backend draws each kind of instance in one of a frame's two passes instead of in both
 * ({@link FlywheelDrawStages}). The bookkeeping of a kind that stands aside goes on. Only with Create: Propulsion and
 * Flywheel 1.0.x ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.170
 */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.indirect.IndirectCullingGroup", remap = false)
public abstract class FlywheelDrawStageGroupMixin {

    @Shadow(remap = false)
    @Final
    private InstanceType<?> instanceType;

    @Inject(method = {"dispatchCull", "dispatchApply", "submitSolid", "submitTransparent"}, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$onlyInItsPass(CallbackInfo ci) {
        if (FlywheelDrawStages.standsAside(instanceType)) ci.cancel();
    }

    @Inject(method = "hasOitDraws", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$onlyInItsPass(CallbackInfoReturnable<Boolean> cir) {
        if (FlywheelDrawStages.standsAside(instanceType)) cir.setReturnValue(false);
    }
}
