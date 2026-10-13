package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.weather.BoltColours;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LightningBoltRenderer;
import net.minecraft.world.entity.LightningBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Coloured lightning ({@link BoltColours}, 0.1.38): the colour vanilla passes to each quad of a bolt (0.45, 0.45, 0.5)
 * becomes the colour of the weather it strikes in, if that weather gives one. Plain Mixin.
 */
@Mixin(LightningBoltRenderer.class)
public abstract class LightningBoltColourMixin {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/LightningBolt;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String QUAD = "Lnet/minecraft/client/renderer/entity/LightningBoltRenderer;quad(Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/VertexConsumer;FFIFFFFFFFZZZZ)V";

    @Inject(method = RENDER, at = @At("HEAD"))
    private void camafy$boltColourStart(LightningBolt bolt, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers,
                                        int light, CallbackInfo ci) {
        BoltColours.beginBolt(bolt);
    }

    @Inject(method = RENDER, at = @At("RETURN"))
    private void camafy$boltColourEnd(LightningBolt bolt, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers,
                                      int light, CallbackInfo ci) {
        BoltColours.endBolt();
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = QUAD), index = 7)
    private float camafy$boltRed(float red) {
        return BoltColours.component(0, red);
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = QUAD), index = 8)
    private float camafy$boltGreen(float green) {
        return BoltColours.component(1, green);
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = QUAD), index = 9)
    private float camafy$boltBlue(float blue) {
        return BoltColours.component(2, blue);
    }
}
