package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

/**
 * Vanilla's blob shadow drawn as an ellipse, for an entity whose model is turned in the world.
 *
 * <p>Vanilla shades a circle of the renderer's shadow radius under the entity's feet, fading with
 * the height of the feet over the ground. A model turned by a mod (Gravity Unbound's gravity
 * frames, Physgun Unbound's rotate drag) is wrong for that twice: a body lying on its side shades
 * a longer strip of ground, and neither the middle of the model nor its lowest point is where its
 * feet are. This is a port of {@code EntityRenderDispatcher.renderShadow} (1.20.1, checked against
 * the decompiled source) with three generalisations: the blob is centred where the caller says,
 * it is an ellipse whose long axis points the way the caller says, and the vertical fade and the
 * blocks sampled go by the model's lowest point instead of the feet. Given a circle at the feet it
 * draws exactly what vanilla draws.
 *
 * <p>Call it in place of vanilla's shadow from a hook on the dispatcher's {@code render}, with the
 * pose as the dispatcher has it there (translated to the entity's render position): the quads are
 * emitted relative to that position, as vanilla's are. It draws nothing else. Baby mobs get half the
 * radius, as in vanilla. {@link #turnedAboutCentre} works out the blob for the common case of a
 * model turned about the middle of its box.
 *
 * @since 0.1.16
 */
public final class BlobShadow {
    private static final RenderType SHADOW_RENDER_TYPE =
            RenderType.entityShadow(new ResourceLocation("textures/misc/shadow.png"));

    private BlobShadow() {}

    /**
     * A blob: where its centre is on the ground plane, the world Y of the model's lowest point (the
     * fade reference: vanilla's is the feet), the direction of the ellipse's long axis in the ground
     * plane (unit, world XZ) and its two radii. {@code longRadius == shortRadius} is a circle.
     */
    public record Blob(double centreX, double centreZ, double lowestY,
                       double longX, double longZ, float longRadius, float shortRadius) {

        /** Vanilla's own shadow: a circle of {@code radius} under the feet. */
        public static Blob vanilla(Entity entity, float partialTick, float radius) {
            double x = Mth.lerp(partialTick, entity.xOld, entity.getX());
            double y = Mth.lerp(partialTick, entity.yOld, entity.getY());
            double z = Mth.lerp(partialTick, entity.zOld, entity.getZ());
            return new Blob(x, z, y, 1.0, 0.0, radius, radius);
        }
    }

    /**
     * The blob for a model turned about the middle of its box, so that its centre stays over the
     * entity's position: {@code modelUp} is where the model's own up axis points in the world after
     * the turn (a unit vector; {@code (0, 1, 0)} gives vanilla's circle). The ellipse lies along the
     * horizontal part of that axis: its long radius grows from the shadow radius toward half the
     * model's height as the model tips over (a body on its side shades its length), the short radius
     * stays the shadow radius, and the lowest point is the box's lowest corner after the turn.
     *
     * @param radius the renderer's shadow radius, as the dispatcher passes it (baby mobs are halved here)
     */
    public static Blob turnedAboutCentre(Entity entity, float partialTick, Vector3f modelUp, float radius) {
        if (entity instanceof Mob mob && mob.isBaby()) radius *= 0.5F;
        double x = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double y = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double z = Mth.lerp(partialTick, entity.zOld, entity.getZ());
        double halfHeight = entity.getBbHeight() * 0.5;
        double halfWidth = entity.getBbWidth() * 0.5;
        double upY = Mth.clamp(modelUp.y(), -1.0F, 1.0F);
        double horizontality = Math.min(1.0, Math.sqrt(modelUp.x() * modelUp.x() + modelUp.z() * modelUp.z()));
        double longX = 1.0;
        double longZ = 0.0;
        if (horizontality > 1.0E-4) {
            longX = modelUp.x() / horizontality;
            longZ = modelUp.z() / horizontality;
        }
        float longRadius = (float) Math.max(radius, radius * Math.abs(upY) + halfHeight * horizontality);
        double lowestY = y + halfHeight - (halfHeight * Math.abs(upY) + halfWidth * horizontality);
        return new Blob(x, z, lowestY, longX, longZ, longRadius, radius);
    }

    /**
     * Draws the blob. {@code weight} is the shadow's strength as the dispatcher computed it (its
     * distance fade times the renderer's shadow strength); nothing is drawn for a weight of zero or
     * less, as in vanilla.
     */
    public static void render(PoseStack poseStack, MultiBufferSource buffers, Entity entity, float weight,
                              float partialTick, LevelReader level, Blob blob) {
        if (weight <= 0.0F || blob.longRadius() <= 0.0F || blob.shortRadius() <= 0.0F) return;
        double ex = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double ey = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double ez = Mth.lerp(partialTick, entity.zOld, entity.getZ());
        double cx = blob.centreX();
        double cz = blob.centreZ();
        double lowY = blob.lowestY();
        float reach = Math.max(blob.longRadius(), blob.shortRadius());
        float depth = Math.min(weight / 0.5F, reach);
        int minX = Mth.floor(cx - reach);
        int maxX = Mth.floor(cx + reach);
        int minY = Mth.floor(lowY - depth);
        int maxY = Mth.floor(lowY);
        int minZ = Mth.floor(cz - reach);
        int maxZ = Mth.floor(cz + reach);
        double perpX = -blob.longZ();
        double perpZ = blob.longX();
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer consumer = buffers.getBuffer(SHADOW_RENDER_TYPE);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                cursor.set(x, 0, z);
                ChunkAccess chunk = level.getChunk(cursor);
                for (int y = minY; y <= maxY; y++) {
                    cursor.setY(y);
                    float alpha = weight - (float) (lowY - cursor.getY()) * 0.5F;
                    blockShadow(pose, consumer, chunk, level, cursor, ex, ey, ez, cx, cz,
                            blob.longX(), blob.longZ(), perpX, perpZ, blob.longRadius(), blob.shortRadius(), alpha);
                }
            }
        }
    }

    /**
     * Vanilla's {@code renderBlockShadow} with the texture laid along the ellipse: u runs along the
     * long axis and v along the short one, both from the blob's centre, so the same round texture
     * comes out stretched. Vertices are relative to the entity's render position, like the pose.
     */
    private static void blockShadow(PoseStack.Pose pose, VertexConsumer consumer, ChunkAccess chunk, LevelReader level,
                                    BlockPos pos, double ex, double ey, double ez, double cx, double cz,
                                    double longX, double longZ, double perpX, double perpZ,
                                    float longRadius, float shortRadius, float alpha) {
        BlockPos below = pos.below();
        BlockState state = chunk.getBlockState(below);
        if (state.getRenderShape() == RenderShape.INVISIBLE || level.getMaxLocalRawBrightness(pos) <= 3) return;
        if (!state.isCollisionShapeFullBlock(chunk, below)) return;
        VoxelShape shape = state.getShape(chunk, below);
        if (shape.isEmpty()) return;
        float brightness = LightTexture.getBrightness(level.dimensionType(), level.getMaxLocalRawBrightness(pos));
        float quadAlpha = alpha * 0.5F * brightness;
        if (quadAlpha < 0.0F) return;
        if (quadAlpha > 1.0F) quadAlpha = 1.0F;
        AABB bounds = shape.bounds();
        double x0 = pos.getX() + bounds.minX;
        double x1 = pos.getX() + bounds.maxX;
        double top = pos.getY() + bounds.minY;
        double z0 = pos.getZ() + bounds.minZ;
        double z1 = pos.getZ() + bounds.maxZ;
        float fx0 = (float) (x0 - ex);
        float fx1 = (float) (x1 - ex);
        float fy = (float) (top - ey);
        float fz0 = (float) (z0 - ez);
        float fz1 = (float) (z1 - ez);
        vertex(pose, consumer, quadAlpha, fx0, fy, fz0,
                along(x0, z0, cx, cz, longX, longZ, longRadius), along(x0, z0, cx, cz, perpX, perpZ, shortRadius));
        vertex(pose, consumer, quadAlpha, fx0, fy, fz1,
                along(x0, z1, cx, cz, longX, longZ, longRadius), along(x0, z1, cx, cz, perpX, perpZ, shortRadius));
        vertex(pose, consumer, quadAlpha, fx1, fy, fz1,
                along(x1, z1, cx, cz, longX, longZ, longRadius), along(x1, z1, cx, cz, perpX, perpZ, shortRadius));
        vertex(pose, consumer, quadAlpha, fx1, fy, fz0,
                along(x1, z0, cx, cz, longX, longZ, longRadius), along(x1, z0, cx, cz, perpX, perpZ, shortRadius));
    }

    /** Texture coordinate of a ground point along one axis of the blob: 0.5 at the centre, 0 and 1 at the rim. */
    private static float along(double px, double pz, double cx, double cz, double axisX, double axisZ, float axisRadius) {
        double along = (px - cx) * axisX + (pz - cz) * axisZ;
        return (float) (-along / 2.0 / axisRadius + 0.5);
    }

    /** Vanilla's {@code shadowVertex}. */
    private static void vertex(PoseStack.Pose pose, VertexConsumer consumer, float alpha,
                               float x, float y, float z, float u, float v) {
        Vector3f p = pose.pose().transformPosition(x, y, z, new Vector3f());
        consumer.vertex(p.x(), p.y(), p.z(), 1.0F, 1.0F, 1.0F, alpha, u, v, OverlayTexture.NO_OVERLAY, 15728880, 0.0F, 1.0F, 0.0F);
    }
}
