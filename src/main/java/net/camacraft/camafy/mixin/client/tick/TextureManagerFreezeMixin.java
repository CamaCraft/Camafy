package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.client.tick.ClientTickRates;
import net.minecraft.client.renderer.texture.TextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.20.3's {@code Minecraft.tick}: animated textures stand still while the game doesn't run normally. @since 0.1.57 */
@Mixin(TextureManager.class)
public abstract class TextureManagerFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenTextures(CallbackInfo ci) {
        if (!ClientTickRates.runsNormally()) ci.cancel();
    }
}
