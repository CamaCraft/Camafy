package net.camacraft.camafy.mixin.client.renderscale;

import net.camacraft.camafy.client.compat.renderscale.RenderScaleCopy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** RenderScale's copy of its picture onto the game's target is made without blending ({@link RenderScaleCopy}). By name, optional, only with 2.0.0-beta.1. */
@Pseudo
@Mixin(targets = "dev.zelo.renderscale.RenderScale", remap = false)
public abstract class RenderScaleCopyMixin {
    @Inject(method = "setShouldScale", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$withoutBlending(boolean shouldScale, CallbackInfo ci) {
        if (!shouldScale) RenderScaleCopy.beforeCopy();
    }
}
