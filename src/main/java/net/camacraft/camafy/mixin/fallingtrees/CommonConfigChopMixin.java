package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.TreeHandOver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The settings of Falling Trees that don't apply to a tree already chopped through ({@link TreeHandOver}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.config.CommonConfig", remap = false)
public abstract class CommonConfigChopMixin {
    @Inject(method = "getRequireFullGroundSeparation", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$fromTheCutUp(CallbackInfoReturnable<Boolean> cir) {
        if (TreeHandOver.handing()) cir.setReturnValue(false);
    }

    @Inject(method = "getTreeSeparation", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$withWhatGrewIntoIt(CallbackInfoReturnable<Boolean> cir) {
        if (TreeHandOver.handing()) cir.setReturnValue(false);
    }
}
