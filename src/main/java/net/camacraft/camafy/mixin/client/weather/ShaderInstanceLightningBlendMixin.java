package net.camacraft.camafy.mixin.client.weather;

import com.mojang.blaze3d.shaders.BlendMode;
import net.camacraft.camafy.client.weather.LightningBlend;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code lightning_blend}: the lightning shader keeps the blend its render type set ({@link LightningBlend}).
 * An injection at the head of {@code ShaderInstance.apply}, before the shader's own blend mode is applied; it stacks
 * with other mods' injections there. Plain Mixin.
 */
@Mixin(ShaderInstance.class)
public abstract class ShaderInstanceLightningBlendMixin {
    @Shadow
    @Final
    private BlendMode blend;

    @Inject(method = "apply()V", at = @At("HEAD"))
    private void camafy$lightningKeepsItsBlend(CallbackInfo ci) {
        LightningBlend.beforeApply((ShaderInstance) (Object) this, blend);
    }
}
