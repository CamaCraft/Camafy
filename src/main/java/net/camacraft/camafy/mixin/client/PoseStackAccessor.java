package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Deque;

/**
 * The entries of a {@link PoseStack}, bottom first. Camafy's GUI portrait fix needs the entries
 * between the caller's pose and the top of the stack, not just {@code last()}: see
 * {@link net.camacraft.camafy.client.render.PortraitPose}.
 */
@Mixin(PoseStack.class)
public interface PoseStackAccessor {
    @Accessor("poseStack")
    Deque<PoseStack.Pose> camafy$poses();
}
