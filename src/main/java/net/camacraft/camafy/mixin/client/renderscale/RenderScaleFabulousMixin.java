package net.camacraft.camafy.mixin.client.renderscale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.PostChain;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabulous graphics put water, glass, clouds, particles and dropped items together with the world in the picture the world
 * is drawn into (0.1.170, patch {@code renderscale_fabulous}).
 *
 * <p>With Fabulous graphics these layers are drawn into pictures of their own and combined at the end by a chain of passes,
 * which is made for the game's own picture whenever resources load. RenderScale has the world drawn into another one and
 * copies that over the game's when the world is done: the combined picture was overwritten, and all of those layers were
 * gone, at any scale. Where the chain was made for another picture than the one in use it is made again, and where that one
 * has another size the layers take it.</p>
 */
@Mixin(LevelRenderer.class)
public abstract class RenderScaleFabulousMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Nullable private PostChain transparencyChain;
    @Shadow @Nullable private RenderTarget translucentTarget;

    /** The picture the chain was made for. */
    @Unique
    @Nullable
    private RenderTarget camafy$combinedInto;

    @Shadow
    private void initTransparency() {
        throw new AssertionError();
    }

    @Inject(method = "initTransparency", at = @At("RETURN"))
    private void camafy$madeFor(CallbackInfo ci) {
        camafy$combinedInto = minecraft.getMainRenderTarget();
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void camafy$intoTheWorldsPicture(PoseStack pose, float partialTick, long nanos, boolean outline, Camera camera, GameRenderer renderer,
                                             LightTexture light, Matrix4f projection, CallbackInfo ci) {
        if (transparencyChain == null) return;
        RenderTarget world = minecraft.getMainRenderTarget();
        if (camafy$combinedInto != world) {
            initTransparency();
        } else if (translucentTarget != null && (translucentTarget.width != world.width || translucentTarget.height != world.height)) {
            transparencyChain.resize(world.width, world.height);
        } else {
            return;
        }
        world.bindWrite(true); // (new targets leave none bound)
    }
}
