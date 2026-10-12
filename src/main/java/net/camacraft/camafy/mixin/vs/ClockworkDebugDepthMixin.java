package net.camacraft.camafy.mixin.vs;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clockwork 0.5's Kelvin duct debug lines ({@code KelvinEdgeRenderer.render}, drawn while the F3 screen is open, from
 * its {@code AFTER_PARTICLES} handler, just before the clouds) switch depth writes and the depth test off and never
 * put them back. The owner (2026-10-12): "when the F3 debug menu is opened, the clouds render extremely glitchy
 * looking": Embeddium draws the clouds in two passes, depth first, then colour where the depth matches, and with the
 * depth state Clockwork left the second pass kept only scattered lines of them. This puts the depth state back as
 * Clockwork found it (read only while F3 is open, the only time it draws). Applied only with Clockwork 0.5.x
 * ({@code CamafyMixinPlugin}); plain Mixin, by name.
 *
 * @since 0.1.37
 */
@Pseudo
@Mixin(targets = "org.valkyrienskies.clockwork.client.render.debug.KelvinEdgeRenderer", remap = false)
public abstract class ClockworkDebugDepthMixin {
    @Unique
    private static boolean camafy$saved, camafy$depthMask, camafy$depthTest;

    @Inject(method = "render(Lnet/minecraft/client/multiplayer/ClientLevel;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;)V",
            at = @At("HEAD"), require = 0)
    private static void camafy$saveDepth(ClientLevel level, PoseStack poseStack, Camera camera, CallbackInfo ci) {
        camafy$saved = Minecraft.getInstance().options.renderDebug;
        if (!camafy$saved) return;
        camafy$depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        camafy$depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    }

    @Inject(method = "render(Lnet/minecraft/client/multiplayer/ClientLevel;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;)V",
            at = @At("RETURN"), require = 0)
    private static void camafy$restoreDepth(ClientLevel level, PoseStack poseStack, Camera camera, CallbackInfo ci) {
        if (!camafy$saved) return;
        camafy$saved = false;
        RenderSystem.depthMask(camafy$depthMask);
        if (camafy$depthTest) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
    }
}
