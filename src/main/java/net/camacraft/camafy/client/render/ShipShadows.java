package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

/**
 * Shadows and Valkyrien Skies ships.
 *
 * <p><b>Ships cast a shadow.</b> Vanilla shades the ground under every entity; a ship, which is
 * not an entity, cast none. After the entities of each frame this draws a blob under every loaded
 * ship near the camera: one ellipse the size of the ship's footprint (its block bounds turned by
 * the pose it is drawn in this frame), laid on the first solid ground under it, fading with the
 * ship's height over that ground across a distance that grows with the ship's size (a raft's
 * shadow is gone a few blocks up, a large airship's is still faint twenty blocks up) and shrinking
 * with its scale. The same blob texture, render type and ground rules as vanilla's entity shadow.
 * Cost is capped: columns are sampled in strides so no ship costs more than
 * {@link #MAX_COLUMNS_PER_SHIP} columns a frame, and all ships together no more than
 * {@link #MAX_COLUMNS_PER_FRAME}. Config {@code render.shipShadows} / {@code shipShadowStrength};
 * vanilla's entity-shadows option turns these off too.
 *
 * <p><b>Entities on ships cast a shadow on the deck.</b> Vanilla samples the world blocks under an
 * entity, and the deck of a ship lives in the shipyard, so a mob standing on a ship cast nothing.
 * {@link #under} answers which ship an entity stands on and how that ship is drawn this frame, and
 * {@link BlobShadow#render(PoseStack, MultiBufferSource, Entity, float, float,
 * net.minecraft.world.level.LevelReader, BlobShadow.Blob, ShipShadowContext)} lays the blob out and
 * samples it in ship space, drawing the quads where the ship's blocks are drawn. Camafy's own hook
 * on the dispatcher does this for every entity drawn the ordinary way; a mod that draws a shadow of
 * its own through {@code BlobShadow} passes the same context. Config
 * {@code render.entityShadowsOnShips}.
 *
 * @since 0.1.18
 */
public final class ShipShadows {
    /** Columns (ground samples) all ships together may cost a frame. */
    public static final int MAX_COLUMNS_PER_FRAME = 6000;
    /** Columns one ship may cost a frame; bigger footprints are sampled in strides. */
    public static final int MAX_COLUMNS_PER_SHIP = 1600;
    /** Ships further than this from the camera cast nothing (and never beyond the render distance). */
    private static final double MAX_RANGE = 160.0;
    /** Ticks since VS last recorded the entity standing on a ship within which it still counts. */
    private static final int COYOTE_TICKS = 3;
    /** The shadow's footprint is a little smaller than the hull. */
    private static final double FOOTPRINT = 0.9;

    private ShipShadows() {}

    /** Registers the ship-shadow pass. Called once from {@code CamafyClient.init}. */
    public static void bootstrap(IEventBus forgeBus) {
        forgeBus.addListener(ShipShadows::onRenderStage);
    }

    /**
     * The ship the entity's shadow should fall on, as it is drawn this frame, or null: no Valkyrien
     * Skies, the option off, a GUI portrait, the entity not on a loaded ship, or one VS draws with
     * the ship's own transform (seated on a helm or seat, or living in the shipyard), whose pose is
     * not the plain one the blob maths expects and which is left to vanilla.
     */
    @Nullable
    public static ShipShadowContext under(Entity entity, float partialTick) {
        if (!CamafyClientConfig.entityShadowsOnShips() || !Ships.available()) return null;
        if (GuiEntityRender.active()) return null;
        if (ShipEntities.drawnWithShipTransform(entity, partialTick)) return null;
        ShipRef ship = ShipEntities.standingOn(entity, COYOTE_TICKS);
        if (ship == null) ship = ShipEntities.shipUnderfoot(entity);
        if (ship == null || !ship.isLoaded()) return null;
        Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
        Matrix4d worldToShip = ship.worldToShip(ShipRef.Pose.RENDER);
        if (shipToWorld == null || worldToShip == null) return null;
        double scale = ship.scale(ShipRef.Pose.RENDER);
        return new ShipShadowContext(ship, shipToWorld, worldToShip, scale > 1.0E-6 ? scale : 1.0);
    }

    private static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (!CamafyClientConfig.shipShadows() || !Ships.available()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !mc.options.entityShadows().get()) return;
        float strength = CamafyClientConfig.shipShadowStrength();
        if (strength <= 0.0F) return;
        Vec3 camera = event.getCamera().getPosition();
        double range = Math.min(MAX_RANGE, mc.options.getEffectiveRenderDistance() * 16.0);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        int[] budget = {MAX_COLUMNS_PER_FRAME};
        Ships.forEachLoaded(level, ship -> {
            if (budget[0] <= 0) return;
            try {
                budget[0] -= draw(ship, level, poseStack, buffers, camera, range, strength, Math.min(MAX_COLUMNS_PER_SHIP, budget[0]));
            } catch (RuntimeException ignored) {
                // a ship half unloaded this frame: no shadow for it this frame
            }
        });
        buffers.endBatch(BlobShadow.renderType());
    }

    /** Draws one ship's shadow and returns how many columns it sampled. */
    private static int draw(ShipRef ship, ClientLevel level, PoseStack poseStack, MultiBufferSource buffers,
                            Vec3 camera, double range, float strength, int maxColumns) {
        if (!ship.isLoaded() || maxColumns <= 0) return 0;
        BoundingBox blocks = ship.shipyardBlocks();
        Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
        if (blocks == null || shipToWorld == null) return 0;
        double scale = ship.scale(ShipRef.Pose.RENDER);
        if (!(scale > 1.0E-6)) scale = 1.0;

        // the hull's corners as drawn this frame
        double x0 = blocks.minX(), x1 = blocks.maxX() + 1.0;
        double y0 = blocks.minY(), y1 = blocks.maxY() + 1.0;
        double z0 = blocks.minZ(), z1 = blocks.maxZ() + 1.0;
        double[] cornerX = new double[8], cornerZ = new double[8];
        double centreX = 0.0, centreZ = 0.0, lowestY = Double.MAX_VALUE;
        Vector3d point = new Vector3d();
        int i = 0;
        for (int cx = 0; cx < 2; cx++) {
            for (int cy = 0; cy < 2; cy++) {
                for (int cz = 0; cz < 2; cz++) {
                    point.set(cx == 0 ? x0 : x1, cy == 0 ? y0 : y1, cz == 0 ? z0 : z1);
                    shipToWorld.transformPosition(point);
                    cornerX[i] = point.x;
                    cornerZ[i] = point.z;
                    centreX += point.x;
                    centreZ += point.z;
                    lowestY = Math.min(lowestY, point.y);
                    i++;
                }
            }
        }
        centreX /= 8.0;
        centreZ /= 8.0;

        // the camera fade, over a range that suits a ship rather than vanilla's 16 blocks
        double dx = centreX - camera.x, dy = lowestY - camera.y, dz = centreZ - camera.z;
        float weight = (float) (strength * (1.0 - (dx * dx + dy * dy + dz * dz) / (range * range)));
        if (weight <= 0.02F) return 0;

        // the long axis: the hull's longer side, as it points this frame, flattened onto the ground
        double sizeX = (x1 - x0) * scale, sizeZ = (z1 - z0) * scale;
        Vector3d axis = shipToWorld.transformDirection(sizeX >= sizeZ ? new Vector3d(1, 0, 0) : new Vector3d(0, 0, 1));
        double flat = Math.sqrt(axis.x * axis.x + axis.z * axis.z);
        double longX = 1.0, longZ = 0.0;
        if (flat > 1.0E-3) {
            longX = axis.x / flat;
            longZ = axis.z / flat;
        }
        double perpX = -longZ, perpZ = longX;
        // the footprint's half extents along those axes, from the corners
        double alongMax = 0.0, acrossMax = 0.0;
        for (int c = 0; c < 8; c++) {
            double rx = cornerX[c] - centreX, rz = cornerZ[c] - centreZ;
            alongMax = Math.max(alongMax, Math.abs(rx * longX + rz * longZ));
            acrossMax = Math.max(acrossMax, Math.abs(rx * perpX + rz * perpZ));
        }
        float longRadius = (float) (alongMax * FOOTPRINT);
        float shortRadius = (float) (acrossMax * FOOTPRINT);
        float reach = Math.max(longRadius, shortRadius);
        if (reach < 0.2F || shortRadius < 0.05F) return 0;

        // the ground fade: a raft's shadow is gone a few blocks up, a big airship's still faint far up
        double fadeDistance = Mth.clamp(Math.max(sizeX, sizeZ), 2.0, 24.0);

        int minX = Mth.floor(centreX - reach), maxX = Mth.floor(centreX + reach);
        int minZ = Mth.floor(centreZ - reach), maxZ = Mth.floor(centreZ + reach);
        int columns = (maxX - minX + 1) * (maxZ - minZ + 1);
        int stride = Math.max(1, Mth.ceil(Math.sqrt(columns / (double) maxColumns)));
        int topY = Mth.floor(lowestY);
        int bottomY = Mth.floor(lowestY - fadeDistance);
        double outside = 1.0 + stride / (double) reach;
        double outsideSq = outside * outside;

        poseStack.pushPose();
        poseStack.translate(centreX - camera.x, lowestY - camera.y, centreZ - camera.z);
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer consumer = buffers.getBuffer(BlobShadow.renderType());
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int sampled = 0;
        for (int z = minZ; z <= maxZ; z += stride) {
            for (int x = minX; x <= maxX; x += stride) {
                double cellX = x + stride * 0.5, cellZ = z + stride * 0.5;
                double u = ((cellX - centreX) * longX + (cellZ - centreZ) * longZ) / longRadius;
                double v = ((cellX - centreX) * perpX + (cellZ - centreZ) * perpZ) / shortRadius;
                if (u * u + v * v > outsideSq) continue;
                sampled++;
                // the first solid, lit ground under the hull within the fade distance
                for (int y = topY; y >= bottomY; y--) {
                    cursor.set(x, y, z);
                    BlockPos below = cursor.below();
                    BlockState state = level.getBlockState(below);
                    if (state.getRenderShape() == RenderShape.INVISIBLE) continue;
                    if (!state.isCollisionShapeFullBlock(level, below)) continue;
                    VoxelShape shape = state.getShape(level, below);
                    if (shape.isEmpty()) continue;
                    int light = level.getMaxLocalRawBrightness(cursor);
                    if (light <= 3) break;
                    float alpha = (float) (weight * (1.0 - (lowestY - y) / fadeDistance));
                    if (alpha <= 0.0F) break;
                    float brightness = LightTexture.getBrightness(level.dimensionType(), light);
                    float quadAlpha = Math.min(1.0F, alpha * 0.5F * brightness);
                    AABB bounds = shape.bounds();
                    double top = y + bounds.minY;
                    double qx0 = x, qx1 = x + stride, qz0 = z, qz1 = z + stride;
                    float fx0 = (float) (qx0 - centreX), fx1 = (float) (qx1 - centreX);
                    float fy = (float) (top - lowestY);
                    float fz0 = (float) (qz0 - centreZ), fz1 = (float) (qz1 - centreZ);
                    BlobShadow.vertex(pose, consumer, quadAlpha, fx0, fy, fz0,
                            BlobShadow.along(qx0, qz0, centreX, centreZ, longX, longZ, longRadius),
                            BlobShadow.along(qx0, qz0, centreX, centreZ, perpX, perpZ, shortRadius));
                    BlobShadow.vertex(pose, consumer, quadAlpha, fx0, fy, fz1,
                            BlobShadow.along(qx0, qz1, centreX, centreZ, longX, longZ, longRadius),
                            BlobShadow.along(qx0, qz1, centreX, centreZ, perpX, perpZ, shortRadius));
                    BlobShadow.vertex(pose, consumer, quadAlpha, fx1, fy, fz1,
                            BlobShadow.along(qx1, qz1, centreX, centreZ, longX, longZ, longRadius),
                            BlobShadow.along(qx1, qz1, centreX, centreZ, perpX, perpZ, shortRadius));
                    BlobShadow.vertex(pose, consumer, quadAlpha, fx1, fy, fz0,
                            BlobShadow.along(qx1, qz0, centreX, centreZ, longX, longZ, longRadius),
                            BlobShadow.along(qx1, qz0, centreX, centreZ, perpX, perpZ, shortRadius));
                    break;
                }
            }
        }
        poseStack.popPose();
        return sampled;
    }
}
