package net.camacraft.camafy.mixin.client.renderscale;

import com.bawnorton.mixinsquared.TargetHandler;
import com.mojang.blaze3d.platform.Window;
import net.camacraft.camafy.client.compat.renderscale.RenderScaleGuiScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * RenderScale's GUI scale hook keeps the fraction of the window's GUI scale ({@link RenderScaleGuiScale}, patch
 * {@code renderscale_gui_scale}): its handler on {@code Window.getGuiScale} is answered by Camafy before it runs.
 * Through MixinSquared's handler targeting, after RenderScale's mixin is merged (priority above its 1000); the plugin
 * applies this only with RenderScale 2.0.0-beta.1, and nothing happens if the handler isn't found.
 */
@Mixin(value = Window.class, priority = 1500)
public abstract class RenderScaleGuiScaleMixin {
    @TargetHandler(mixin = "dev.zelo.renderscale.mixin.MixinWindow", name = "renderScale$modifyGuiScale")
    @Inject(method = "@MixinSquared:Handler", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$keepTheFraction(double original, CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue(RenderScaleGuiScale.scaled(original));
    }
}
