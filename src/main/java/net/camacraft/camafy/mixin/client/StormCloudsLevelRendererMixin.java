package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.weather.CloudShading;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Storm clouds ({@link CloudShading}): the cloud pass of {@code renderLevel}, bracketed from outside
 * {@code renderClouds} (which Embeddium and Backported Clouds replace or cancel), with the view the clouds are
 * drawn in. Stands down quietly if another mod moved the call ({@code require = 0}).
 */
@Mixin(LevelRenderer.class)
public abstract class StormCloudsLevelRendererMixin {
    @Inject(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V"))
    private void camafy$stormCloudsStart(PoseStack poseStack, float partialTick, long finishNanoTime, boolean renderBlockOutline,
                                         Camera camera, GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f projection,
                                         CallbackInfo ci) {
        CloudShading.begin(poseStack, camera, partialTick);
    }

    @Inject(method = "renderLevel", require = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V"))
    private void camafy$stormCloudsEnd(PoseStack poseStack, float partialTick, long finishNanoTime, boolean renderBlockOutline,
                                       Camera camera, GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f projection,
                                       CallbackInfo ci) {
        CloudShading.end();
    }
}
