package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.TreeHandOver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Why Falling Trees leaves a chopped tree standing ({@link TreeHandOver}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.tree.TreeRegistry", remap = false)
public abstract class TreeRegistryChopMixin {
    @Inject(method = "analyze", at = @At("RETURN"), remap = false)
    private void camafy$judged(CallbackInfoReturnable<Object> cir) {
        TreeHandOver.judged(cir.getReturnValue());
    }
}
