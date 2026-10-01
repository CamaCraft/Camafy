package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4dc;
import org.joml.Vector3d;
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
 * <p>Since 0.1.18 a blob can fall on the deck of a Valkyrien Skies ship: pass the
 * {@link ShipShadowContext} from {@link ShipShadows#under} and it is laid out and sampled in ship
 * space, its quads drawn where the ship's blocks are drawn this frame.
 *
 * @since 0.1.16
 */
public final class BlobShadow {
    private static final RenderType SHADOW_RENDER_TYPE =
            RenderType.entityShadow(new ResourceLocation("textures/misc/shadow.png"));
    /** Ship-space blobs never sample further than this from their centre (a huge entity on a tiny ship). */
    private static final float MAX_SHIP_REACH = 32.0F;

    private BlobShadow() {}

    /** The render type the blob is drawn with (vanilla's entity shadow). */
    public static RenderType renderType() {
        return SHADOW_RENDER_TYPE;
    }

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
     * Draws the blob, on the deck of a ship when {@code ship} is given (see {@link ShipShadows#under})
     * and on the ground under the entity otherwise.
     *
     * <p>On a ship the shadow falls the way vanilla's does, down (the entity's gravity's down when a
     * gravity mod holds it to a wall, then measured from its feet), but it is found and drawn on the
     * ship's blocks: that direction is turned into ship space and snapped to the ship axis nearest to
     * it, so an entity standing on a ship that lies on its side (or upside down) shades the face it
     * stands on, not only the ship's top. The blob's centre, long axis and
     * lowest point go into ship space and its radii into ship units; vanilla's ground rules (a full
     * collision block under a cell lit above 3) run on the shipyard's blocks and light; each quad lies
     * on the face of the block toward the entity and comes back through the ship's drawn transform,
     * relative to the entity's render position like the pose. Vanilla's fade of half a strength per
     * block of height counts world blocks, so a miniaturised ship's deck fades it no faster than a
     * full-size one.
     *
     * @since 0.1.18 (any face of the ship since 0.1.19)
     */
    public static void render(PoseStack poseStack, MultiBufferSource buffers, Entity entity, float weight,
                              float partialTick, LevelReader level, Blob blob, @Nullable ShipShadowContext ship) {
        if (ship == null) {
            render(poseStack, buffers, entity, weight, partialTick, level, blob);
            return;
        }
        if (weight <= 0.0F || blob.longRadius() <= 0.0F || blob.shortRadius() <= 0.0F) return;
        double scale = ship.scale() > 1.0E-6 ? ship.scale() : 1.0;
        Matrix4dc worldToShip = ship.worldToShip();
        Matrix4dc shipToWorld = ship.shipToWorld();
        double ex = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double ey = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double ez = Mth.lerp(partialTick, entity.zOld, entity.getZ());

        // the entity's own down (world down, or its gravity's when a gravity mod holds it to a wall) in
        // ship space, snapped to the nearest ship axis: the axis the shadow falls along. A body held
        // sideways measures from its feet, which are on the face it stands on.
        net.minecraft.world.phys.Vec3 pull = net.camacraft.camafy.compat.gravity.Gravity.pullDirection(entity);
        boolean sideways = pull != null && pull.y > -0.999;
        Vector3d downShip = worldToShip.transformDirection(sideways
                ? new Vector3d(pull.x, pull.y, pull.z) : new Vector3d(0.0, -1.0, 0.0));
        Direction down = Direction.getNearest(downShip.x, downShip.y, downShip.z);
        Direction.Axis a = down.getAxis();
        int step = down.getAxisDirection().getStep();
        // the face plane's two axes, U and V, with V x U pointing out of the face (toward the entity),
        // so the quads wind the way vanilla's up-facing ones do
        Direction.Axis[] plane = otherAxes(a);
        Direction.Axis ua = plane[0], va = plane[1];
        if (axisVector(va).cross(axisVector(ua)).dot(stepVector(down.getOpposite())) < 0.0) {
            Direction.Axis t = ua;
            ua = va;
            va = t;
        }

        Vector3d centre = worldToShip.transformPosition(sideways
                ? new Vector3d(ex, ey, ez) : new Vector3d(blob.centreX(), blob.lowestY(), blob.centreZ()));
        double cu = component(centre, ua), cv = component(centre, va), ca = component(centre, a);
        Vector3d axis = worldToShip.transformDirection(new Vector3d(blob.longX(), 0.0, blob.longZ()));
        double lu = component(axis, ua), lv = component(axis, va);
        double flat = Math.sqrt(lu * lu + lv * lv);
        if (flat > 1.0E-6) {
            lu /= flat;
            lv /= flat;
        } else {
            lu = 1.0;
            lv = 0.0;
        }
        double pu = -lv, pv = lu;
        float longRadius = (float) Math.min(MAX_SHIP_REACH, blob.longRadius() / scale);
        float shortRadius = (float) Math.min(MAX_SHIP_REACH, blob.shortRadius() / scale);
        float reach = Math.max(longRadius, shortRadius);
        float depthWorld = Math.min(weight / 0.5F, Math.max(blob.longRadius(), blob.shortRadius()));
        double depth = depthWorld / scale;

        int minU = Mth.floor(cu - reach), maxU = Mth.floor(cu + reach);
        int minV = Mth.floor(cv - reach), maxV = Mth.floor(cv + reach);
        // the cells the entity's lowest point may be in, walking down along the shadow's axis: the
        // cell on the entity's side of a face it stands exactly on (vanilla's floor when down is -,
        // the cell before the boundary when down is +)
        int firstA = step < 0 ? Mth.floor(ca) : Mth.ceil(ca) - 1;
        int lastA = step < 0 ? Mth.floor(ca - depth) : Mth.ceil(ca + depth) - 1;
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer consumer = buffers.getBuffer(SHADOW_RENDER_TYPE);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
        Vector3d corner = new Vector3d();
        for (int v = minV; v <= maxV; v++) {
            for (int u = minU; u <= maxU; u++) {
                for (int k = firstA; step < 0 ? k >= lastA : k <= lastA; k += step) {
                    set(cursor, a, k, ua, u, va, v);
                    below.set(cursor).move(down);
                    BlockState state = level.getBlockState(below);
                    if (state.getRenderShape() == RenderShape.INVISIBLE) continue;
                    if (!state.isCollisionShapeFullBlock(level, below)) continue;
                    int light = level.getMaxLocalRawBrightness(cursor);
                    if (light <= 3) continue;
                    // the face between the cursor cell and the block under it
                    double face = step < 0 ? k : k + 1.0;
                    float alpha = weight - (float) (Math.abs(ca - face) * scale) * 0.5F;
                    float quadAlpha = alpha * 0.5F * LightTexture.getBrightness(level.dimensionType(), light);
                    if (quadAlpha <= 0.0F) continue;
                    if (quadAlpha > 1.0F) quadAlpha = 1.0F;
                    double u0 = u, u1 = u + 1.0, v0 = v, v1 = v + 1.0;
                    faceVertex(pose, consumer, quadAlpha, shipToWorld, corner, a, face, ua, u0, va, v0, ex, ey, ez,
                            along(u0, v0, cu, cv, lu, lv, longRadius), along(u0, v0, cu, cv, pu, pv, shortRadius));
                    faceVertex(pose, consumer, quadAlpha, shipToWorld, corner, a, face, ua, u0, va, v1, ex, ey, ez,
                            along(u0, v1, cu, cv, lu, lv, longRadius), along(u0, v1, cu, cv, pu, pv, shortRadius));
                    faceVertex(pose, consumer, quadAlpha, shipToWorld, corner, a, face, ua, u1, va, v1, ex, ey, ez,
                            along(u1, v1, cu, cv, lu, lv, longRadius), along(u1, v1, cu, cv, pu, pv, shortRadius));
                    faceVertex(pose, consumer, quadAlpha, shipToWorld, corner, a, face, ua, u1, va, v0, ex, ey, ez,
                            along(u1, v0, cu, cv, lu, lv, longRadius), along(u1, v0, cu, cv, pu, pv, shortRadius));
                    ShipShadows.entityQuadsOnShips++;
                }
            }
        }
    }

    /** The two axes other than {@code a}, in X, Y, Z order. */
    private static Direction.Axis[] otherAxes(Direction.Axis a) {
        return switch (a) {
            case X -> new Direction.Axis[]{Direction.Axis.Y, Direction.Axis.Z};
            case Y -> new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z};
            case Z -> new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Y};
        };
    }

    private static Vector3d axisVector(Direction.Axis a) {
        return new Vector3d(a == Direction.Axis.X ? 1 : 0, a == Direction.Axis.Y ? 1 : 0, a == Direction.Axis.Z ? 1 : 0);
    }

    private static Vector3d stepVector(Direction d) {
        return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    private static double component(Vector3d v, Direction.Axis a) {
        return switch (a) {
            case X -> v.x;
            case Y -> v.y;
            case Z -> v.z;
        };
    }

    /** Sets {@code pos} from a coordinate on each of the three axes. */
    private static void set(BlockPos.MutableBlockPos pos, Direction.Axis a, int av, Direction.Axis ua, int uv,
                            Direction.Axis va, int vv) {
        int[] xyz = new int[3];
        xyz[a.ordinal()] = av;
        xyz[ua.ordinal()] = uv;
        xyz[va.ordinal()] = vv;
        pos.set(xyz[0], xyz[1], xyz[2]);
    }

    /** A corner of a ship-space face (at {@code face} along {@code a}), drawn where the ship draws it. */
    private static void faceVertex(PoseStack.Pose pose, VertexConsumer consumer, float alpha, Matrix4dc shipToWorld,
                                   Vector3d corner, Direction.Axis a, double face, Direction.Axis ua, double u,
                                   Direction.Axis va, double v, double ex, double ey, double ez, float tu, float tv) {
        double[] xyz = new double[3];
        xyz[a.ordinal()] = face;
        xyz[ua.ordinal()] = u;
        xyz[va.ordinal()] = v;
        corner.set(xyz[0], xyz[1], xyz[2]);
        shipToWorld.transformPosition(corner);
        vertex(pose, consumer, alpha, (float) (corner.x - ex), (float) (corner.y - ey), (float) (corner.z - ez), tu, tv);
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
    static float along(double px, double pz, double cx, double cz, double axisX, double axisZ, float axisRadius) {
        double along = (px - cx) * axisX + (pz - cz) * axisZ;
        return (float) (-along / 2.0 / axisRadius + 0.5);
    }

    /** Vanilla's {@code shadowVertex}. */
    static void vertex(PoseStack.Pose pose, VertexConsumer consumer, float alpha,
                               float x, float y, float z, float u, float v) {
        Vector3f p = pose.pose().transformPosition(x, y, z, new Vector3f());
        consumer.vertex(p.x(), p.y(), p.z(), 1.0F, 1.0F, 1.0F, alpha, u, v, OverlayTexture.NO_OVERLAY, 15728880, 0.0F, 1.0F, 0.0F);
    }
}
