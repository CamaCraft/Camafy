package net.camacraft.camafy.client.render;

import net.camacraft.camafy.compat.vs.ShipRef;
import org.joml.Matrix4dc;

/**
 * The Valkyrien Skies ship an entity's shadow should fall on, as the ship is drawn this frame:
 * its transforms for the render pose ({@link ShipRef.Pose#RENDER}) and its scale (world units per
 * ship unit; 1/16 for a miniaturised ship). Resolve one with {@link ShipShadows#under} and hand it
 * to {@link BlobShadow#render(com.mojang.blaze3d.vertex.PoseStack, net.minecraft.client.renderer.MultiBufferSource,
 * net.minecraft.world.entity.Entity, float, float, net.minecraft.world.level.LevelReader, BlobShadow.Blob, ShipShadowContext)}:
 * the blob is then laid out and sampled in ship space (the deck lives in the shipyard, far from the
 * entity's world position) and its quads drawn where the ship's blocks are drawn.
 *
 * @since 0.1.18
 */
public record ShipShadowContext(ShipRef ship, Matrix4dc shipToWorld, Matrix4dc worldToShip, double scale) {
}
