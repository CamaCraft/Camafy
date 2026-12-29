package net.camacraft.camafy.mixin.client.flywheel;

import dev.engine_room.flywheel.backend.engine.InstancerKey;
import net.camacraft.camafy.client.render.FlywheelDrawStages;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What Create: Propulsion hides from each pass of Flywheel's instancing backend is what the indirect one leaves out of it:
 * all but the late types from the second pass, those from the first ({@link FlywheelDrawStages}).
 *
 * @since 0.1.170
 */
@Pseudo
@Mixin(targets = "com.deltasf.createpropulsion.propeller.rendering.PropellerRenderControl", remap = false)
public abstract class PropulsionDrawStagesMixin {

    @Inject(method = "shouldSkip", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void camafy$sameSplit(InstancerKey<?> key, CallbackInfoReturnable<Boolean> cir) {
        if (FlywheelDrawStages.splits()) cir.setReturnValue(FlywheelDrawStages.standsAside(key.type()));
    }
}
