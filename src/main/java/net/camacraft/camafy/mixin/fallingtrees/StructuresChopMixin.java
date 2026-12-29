package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.TreeHandOver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Somebody chopped through the whole trunk: a wide one is no floor ({@link TreeHandOver}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.tree.analysis.Structures", remap = false)
public abstract class StructuresChopMixin {
    @Inject(method = "hasFlatLogSlab", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$aWideTrunkIsNoFloor(CallbackInfoReturnable<Boolean> cir) {
        if (TreeHandOver.handing()) cir.setReturnValue(false);
    }
}
