package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.render.GuiEntityRender;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps GUI portraits of entities on Valkyrien Skies ships upright.
 *
 * <p>VS 2.4.11 ({@code MixinEntityRenderDispatcher}, feature shipyard_entities, priority 500)
 * hooks the same spot, just before {@code EntityRenderer.render}: for an entity seated on a ship
 * it pops the pose vanilla pushed, pushes its own and moves it to the seat and turns it with the
 * ship's render rotation (for a shipyard entity its handler does the same; for the passenger of a
 * shipyard vehicle it multiplies in the ship's rotation). In the world that is right. In the
 * inventory the paper doll of a player seated on a turned ship spun with the ship and swept over
 * the rest of the screen.
 *
 * <p>This mixin keeps the default priority (1000), so it is applied after VS's and its callback
 * runs after VS's, right before the entity is drawn. While a portrait is being drawn
 * ({@link GuiEntityRender}) and VS transformed the entity, it puts back exactly the pose vanilla
 * set up there: pop, push, translate by the render position plus the renderer's offset. The
 * stack depth is unchanged, so vanilla's own pop at the end still balances. Entities in the
 * world are never touched.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    @Shadow
    public abstract <T extends Entity> EntityRenderer<? super T> getRenderer(T entity);

    @Inject(method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private <E extends Entity> void camafy$uprightPortrait(E entity, double x, double y, double z, float yaw, float partialTick,
                                                          PoseStack poseStack, MultiBufferSource buffers, int light,
                                                          CallbackInfo ci) {
        if (!GuiEntityRender.active() || !ShipEntities.drawnWithShipTransform(entity, partialTick)) return;
        Vec3 offset = getRenderer(entity).getRenderOffset(entity, partialTick);
        poseStack.popPose();
        poseStack.pushPose();
        poseStack.translate(x + offset.x, y + offset.y, z + offset.z);
    }
}
