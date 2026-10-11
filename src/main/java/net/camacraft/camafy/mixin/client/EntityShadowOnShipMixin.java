package net.camacraft.camafy.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.render.BlobShadow;
import net.camacraft.camafy.client.render.ShipShadowContext;
import net.camacraft.camafy.client.render.ShipShadows;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An entity standing on a Valkyrien Skies ship casts its shadow on the deck.
 *
 * <p>Vanilla's {@code renderShadow} samples the world blocks under the entity; a deck lives in
 * the shipyard, so a mob on a ship cast nothing. This wraps the dispatcher's call: for an entity
 * {@link ShipShadows#under} places on a ship, the blob is drawn in ship space instead
 * ({@link BlobShadow#render(PoseStack, MultiBufferSource, Entity, float, float, LevelReader,
 * BlobShadow.Blob, ShipShadowContext)}); everything else goes to the original call. Priority 900,
 * below the default, so the wraps of mods that draw their own shadow (Gravity Unbound's gravity
 * frames at the default priority, Physgun Unbound's redirect) sit outside this one: an entity
 * they handle gets their shadow, which lands on the deck when they pass the same context, and
 * the entities they hand to the original call get the deck shadow here.
 *
 * <p>A body Valkyrien Skies draws with a ship's transform (seated on a ship, a chair turned into one) casts its shadow
 * straight down from where it is drawn, the pose VS turned with the ship turned back
 * ({@link BlobShadow#renderDrawnAt}, {@code render.seatedShadowsFromSeat}, since 0.1.36): vanilla's shadow, drawn in
 * that turned pose round the body's own position, stood on its edge off to one side under a seat on its side.
 *
 * @since 0.1.18
 */
@Mixin(value = EntityRenderDispatcher.class, priority = 900)
public abstract class EntityShadowOnShipMixin {
    @WrapOperation(method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;renderShadow(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/Entity;FFLnet/minecraft/world/level/LevelReader;F)V"))
    private void camafy$shadowOnShip(PoseStack poseStack, MultiBufferSource buffers, Entity entity, float weight,
                                     float partialTick, LevelReader level, float radius, Operation<Void> original) {
        if (net.camacraft.camafy.client.CamafyClientConfig.entityShadowsOnShips()
                && net.camacraft.camafy.client.CamafyClientConfig.seatedShadowsFromSeat()
                && !net.camacraft.camafy.client.render.GuiEntityRender.active()) {
            net.camacraft.camafy.compat.vs.ShipEntities.DrawnPose drawn =
                    net.camacraft.camafy.compat.vs.ShipEntities.drawnPose(entity, partialTick);
            if (drawn != null) {
                BlobShadow.renderDrawnAt(poseStack, buffers, entity, weight, level, radius, drawn);
                return;
            }
        }
        ShipShadowContext ship = ShipShadows.under(entity, partialTick);
        if (ship == null) {
            original.call(poseStack, buffers, entity, weight, partialTick, level, radius);
            return;
        }
        if (entity instanceof Mob mob && mob.isBaby()) radius *= 0.5F; // as vanilla does inside renderShadow
        BlobShadow.render(poseStack, buffers, entity, weight, partialTick, level,
                BlobShadow.Blob.vanilla(entity, partialTick, radius), ship);
    }
}
