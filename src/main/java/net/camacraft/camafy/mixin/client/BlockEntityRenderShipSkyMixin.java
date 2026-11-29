package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.vs.ShipSkyLight;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Patch {@code ship_sky_light} ({@link ShipSkyLight}): a block entity on a ship that is drawn darker for the sky round it
 * (a chest, a sign, a lectern on a ship in a cave) is handed its light with the same cap. A {@code @ModifyArg} on the
 * light passed to its renderer, so it stacks with other mods' changes there. Plain Mixin.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderShipSkyMixin {
    @ModifyArg(method = "setupAndRender", require = 0, index = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V"))
    private static int camafy$shipSky(BlockEntity blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource buffer, int light, int overlay) {
        return ShipSkyLight.blockEntityLight(blockEntity, light);
    }
}
