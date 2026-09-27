package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.render.GuiEntityRender;
import net.camacraft.camafy.client.render.PortraitPose;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps GUI portraits of entities on Valkyrien Skies ships upright and inside their frame.
 *
 * <p>VS 2.4.11 ({@code MixinEntityRenderDispatcher}, feature shipyard_entities, priority 500)
 * hooks the spot just before {@code EntityRenderer.render}: for an entity seated on a ship it pops
 * the pose vanilla pushed for the entity, pushes its own, moves it to the seat and turns it with
 * the ship (a shipyard entity gets its handler's transform, the passenger of a shipyard vehicle
 * the ship's rotation multiplied in). In the world that is right. In the inventory the paper doll
 * of a player seated on a turned ship spun with the ship and swept over the rest of the screen.
 *
 * <p>Camafy 0.1.3 undid it by popping and pushing again at the same spot, which only works if
 * nothing else pushes there in between. Pehkui (bundled in VS Genesis, among others) pushes two
 * poses at that very spot, and with Pehkui's mixin config registered ahead of Camafy's (both at
 * the default priority) its callback ran between VS's and Camafy's: Camafy popped Pehkui's copy,
 * VS's ship transform stayed, and the doll still rotated.
 *
 * <p>So this no longer relies on who else runs there, or in which order. At HEAD it notes the
 * caller's pose (the portrait frame); right before the renderer runs (priority 2000, so after
 * every default-priority callback at that spot) {@link PortraitPose#restore} rewrites the entity's
 * own pose to vanilla's and carries whatever other mods stacked on top along with it. Nothing is
 * pushed or popped. Entities in the world are never touched: all of it is gated on
 * {@link GuiEntityRender#active()}, and only a pose VS transformed
 * ({@link ShipEntities#drawnWithShipTransform}) is changed.
 */
@Mixin(value = EntityRenderDispatcher.class, priority = 2000)
public abstract class EntityRenderDispatcherMixin {
    /**
     * The caller's pose when a GUI portrait's render began; the entity's own pose is the entry
     * vanilla pushes right above it. Render thread only. Set at HEAD and used, then cleared,
     * before the renderer runs, so a nested dispatcher call from inside a renderer can't mix it up.
     */
    @Unique
    private static PoseStack.Pose camafy$portraitParent;

    @Shadow
    public abstract <T extends Entity> EntityRenderer<? super T> getRenderer(T entity);

    @Inject(method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"))
    private <E extends Entity> void camafy$notePortraitFrame(E entity, double x, double y, double z, float yaw, float partialTick,
                                                            PoseStack poseStack, MultiBufferSource buffers, int light,
                                                            CallbackInfo ci) {
        camafy$portraitParent = GuiEntityRender.active() ? poseStack.last() : null;
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private <E extends Entity> void camafy$uprightPortrait(E entity, double x, double y, double z, float yaw, float partialTick,
                                                          PoseStack poseStack, MultiBufferSource buffers, int light,
                                                          CallbackInfo ci) {
        PoseStack.Pose parent = camafy$portraitParent;
        camafy$portraitParent = null;
        if (parent == null || !GuiEntityRender.active()) return;
        Vec3 offset = getRenderer(entity).getRenderOffset(entity, partialTick);
        PortraitPose.restore(((PoseStackAccessor) poseStack).camafy$poses(), parent,
                x + offset.x, y + offset.y, z + offset.z,
                () -> ShipEntities.drawnWithShipTransform(entity, partialTick));
    }
}
