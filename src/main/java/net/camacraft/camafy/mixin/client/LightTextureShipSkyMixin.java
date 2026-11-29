package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.client.vs.ShipSkyLight;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code ship_sky_light} ({@link ShipSkyLight}): the ships' copies of the lightmap are made again right after the
 * game uploads its own (every mod's change to it is in by then), and while a ship is drawn on the game's own path the
 * lightmap its layer turns on is the ship's copy. Plain Mixin.
 */
@Mixin(LightTexture.class)
public abstract class LightTextureShipSkyMixin {
    @Shadow
    @Final
    private NativeImage lightPixels;

    @Shadow
    @Final
    private DynamicTexture lightTexture;

    @Inject(method = "updateLightTexture(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V", shift = At.Shift.AFTER))
    private void camafy$shipCopies(float partialTick, CallbackInfo ci) {
        ShipSkyLight.lightmapUpdated(lightPixels, lightTexture);
    }

    @Inject(method = "turnOnLightLayer()V", at = @At("TAIL"))
    private void camafy$shipLightmap(CallbackInfo ci) {
        ShipSkyLight.lightLayerOn();
    }
}
