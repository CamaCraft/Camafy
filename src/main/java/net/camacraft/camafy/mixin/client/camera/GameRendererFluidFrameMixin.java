package net.camacraft.camafy.mixin.client.camera;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.camera.FluidInCamera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The window in which {@link FluidInCamera} keeps the camera's fluid: the level pass ({@code renderLevel}), which starts
 * after Valkyrien Skies has moved its ships for the frame (at the head of {@code render}). Both ends of {@code render} close
 * it too, so a level pass cut short by another mod's cancel never leaves it open past its frame.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererFluidFrameMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void camafy$openFluidWindow(float partialTicks, long finishTimeNano, PoseStack poseStack, CallbackInfo ci) {
        FluidInCamera.openWindow();
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void camafy$closeFluidWindow(float partialTicks, long finishTimeNano, PoseStack poseStack, CallbackInfo ci) {
        FluidInCamera.closeWindow();
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void camafy$closeFluidWindowBefore(float partialTicks, long nanoTime, boolean renderLevel, CallbackInfo ci) {
        FluidInCamera.closeWindow();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void camafy$closeFluidWindowAfter(float partialTicks, long nanoTime, boolean renderLevel, CallbackInfo ci) {
        FluidInCamera.closeWindow();
    }
}
