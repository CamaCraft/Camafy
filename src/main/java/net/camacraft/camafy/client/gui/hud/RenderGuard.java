package net.camacraft.camafy.client.gui.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;

import javax.annotation.Nullable;

/**
 * Runs one HUD element's drawing so that an exception can't wreck the rest of the HUD. A draw
 * that throws between {@code pushPose} and {@code popPose} would otherwise leave every later
 * overlay translated, and a tint left in the shader colour would colour them too.
 */
final class RenderGuard {
    private RenderGuard() {}

    /** @return what the body threw, or null if it finished normally. */
    @Nullable
    static Throwable run(GuiGraphics graphics, Runnable body) {
        PoseStack pose = graphics.pose();
        // An extra push copies the current matrix, so the body draws exactly as it would without it.
        pose.pushPose();
        PoseStack.Pose mark = pose.last();
        try {
            body.run();
            return null;
        } catch (RuntimeException | LinkageError e) {
            // Unwind whatever the body pushed and never popped, back to our mark.
            while (pose.last() != mark && !pose.clear()) pose.popPose();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            return e;
        } finally {
            if (pose.last() == mark) pose.popPose();
        }
    }
}
