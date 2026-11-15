package net.camacraft.camafy.mixin.client.flerovium;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.compat.flerovium.SpearIcons;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Which item {@code ItemRenderer.render} is drawing and in what context, for {@link SpearIcons} (0.1.107, 0.1.108): two
 * plain injects, at the head and at every return, that stack with other mods' hooks into the same method. A render
 * another mod cancels at its head never reaches the return: SpearIcons does not count on it. Applied only with
 * Flerovium 1.2 and Backported Spears 1.4 ({@code CamafyMixinPlugin}).
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererSpearIconMixin {
    @Inject(method = "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V",
            at = @At("HEAD"), require = 0)
    private void camafy$spearIconEnter(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers,
                                       int light, int overlay, BakedModel model, CallbackInfo ci) {
        SpearIcons.enter(stack, context);
    }

    @Inject(method = "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V",
            at = @At("RETURN"), require = 0)
    private void camafy$spearIconExit(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack pose, MultiBufferSource buffers,
                                      int light, int overlay, BakedModel model, CallbackInfo ci) {
        SpearIcons.exit(stack);
    }
}
