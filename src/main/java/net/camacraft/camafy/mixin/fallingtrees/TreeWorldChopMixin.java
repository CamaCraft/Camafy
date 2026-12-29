package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.TreeHandOver;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The chopped logs under a falling tree are the ground it stood on ({@link TreeHandOver}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.tree.MinecraftTreeWorld", remap = false)
public abstract class TreeWorldChopMixin {
    @Inject(method = "classifyState", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$theStumpIsGround(BlockState state, CallbackInfoReturnable<Object> cir) {
        Object ground = TreeHandOver.asGround(state);
        if (ground != null) cir.setReturnValue(ground);
    }
}
