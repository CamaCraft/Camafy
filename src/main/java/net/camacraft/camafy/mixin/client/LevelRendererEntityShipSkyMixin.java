package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.vs.ShipSkyLight;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Patch {@code ship_sky_light} ({@link ShipSkyLight}): an entity living in a ship's shipyard (an item frame or a painting
 * on a ship) is drawn with the ship's sky cap. A {@code @ModifyArg} on the light {@code renderEntity} hands the
 * dispatcher, so it stacks with other mods' changes there. Plain Mixin.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererEntityShipSkyMixin {
    @ModifyArg(method = "renderEntity", require = 0, index = 8, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private int camafy$shipSky(Entity entity, double x, double y, double z, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffer, int light) {
        return ShipSkyLight.entityLight(entity, light);
    }
}
