package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.client.weather.BoltColours;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Coloured lightning lights the world in its colour ({@link BoltColours#tintLightmap}, 0.1.39): the finished lightmap,
 * just before it is uploaded, after vanilla's flash (sky light lifted to full) and every mod's per-cell adjustment
 * (Space Events redirects {@code adjustLightmapColors}, so this injects at the upload instead and composes with it).
 * Plain Mixin.
 */
@Mixin(LightTexture.class)
public abstract class LightTextureBoltFlashMixin {
    @Shadow
    @Final
    private NativeImage lightPixels;

    @Inject(method = "updateLightTexture(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V"))
    private void camafy$boltFlashLight(float partialTick, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level != null) BoltColours.tintLightmap(level, lightPixels, partialTick);
    }
}
