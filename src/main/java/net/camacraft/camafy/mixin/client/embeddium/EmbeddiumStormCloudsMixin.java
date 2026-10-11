package net.camacraft.camafy.mixin.client.embeddium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.camacraft.camafy.client.weather.CloudShading;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Storm clouds ({@link CloudShading}) on Embeddium's cloud renderer: its two draws (the depth pass and the colour
 * pass) take Camafy's copy of its {@code clouds} shader that also shades each cell's clouds. Oculus's shader-pack
 * clouds ({@code renderIris}) are left alone.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.immediate.CloudRenderer", remap = false)
public abstract class EmbeddiumStormCloudsMixin {
    @WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;m_253207_(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V"))
    private void camafy$stormClouds(VertexBuffer buffer, Matrix4f modelView, Matrix4f projection, ShaderInstance shader, Operation<Void> original) {
        original.call(buffer, modelView, projection, CloudShading.embeddiumShader(shader));
    }
}
