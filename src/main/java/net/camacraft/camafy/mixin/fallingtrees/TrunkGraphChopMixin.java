package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.TreeHandOver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Which logs belong to a tree that is chopped through ({@link TreeHandOver#logs}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.tree.analysis.TrunkGraph", remap = false)
public abstract class TrunkGraphChopMixin {
    @Inject(method = "flood", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$whatStandsOnTheCut(@Coerce Object world, long origin, @Coerce Object params, CallbackInfoReturnable<Object> cir) {
        Object logs = TreeHandOver.logs(world, origin, params);
        if (logs != null) cir.setReturnValue(logs);
    }
}
