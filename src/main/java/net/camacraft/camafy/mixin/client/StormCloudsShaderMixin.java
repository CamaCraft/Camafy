package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.weather.CloudShading;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Storm clouds ({@link CloudShading}): during the cloud pass, the cloud shader vanilla and Backported Clouds ask for
 * ({@code position_tex_color_normal}) is Camafy's copy that also shades each cell's clouds. Outside the pass, or
 * with storm clouds off or a shader pack on, the getter answers as before.
 */
@Mixin(GameRenderer.class)
public abstract class StormCloudsShaderMixin {
    @Inject(method = "getPositionTexColorNormalShader", at = @At("RETURN"), cancellable = true)
    private static void camafy$stormClouds(CallbackInfoReturnable<ShaderInstance> cir) {
        ShaderInstance original = cir.getReturnValue();
        ShaderInstance shader = CloudShading.vanillaShader(original);
        if (shader != original) cir.setReturnValue(shader);
    }
}
