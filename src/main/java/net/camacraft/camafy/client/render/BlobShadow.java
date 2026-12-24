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
 * <p>Since 0.1.36 it falls on everything under it at once ({@code render.entityShadowsAcrossShips}): the
 * ground and every ship whose blocks are under the disc, on each of their faces that faces up, laid
 * straight down from the disc, so standing where four one-block ships meet shades all four, and the
 * edge of a ship tilted 45 degrees shades both faces under the feet, as one round shadow. "If I have
 * like 4 single block ships and stand in the center so I'm on all 4 at a time, the shadow only shows on
 * one of the ships" (the owner, 2026-10-08): one ship was chosen, and on it one axis.
 *
 * @since 0.1.16
 */
public final class BlobShadow {
    private static final RenderType SHADOW_RENDER_TYPE =
            RenderType.entityShadow(ResourceLocation.parse("textures/misc/shadow.png"));
    /** Ship-space blobs never sample further than this from their centre (a huge entity on a tiny ship). */
    private static final float MAX_SHIP_REACH = 32.0F;
    /** A face whose outward normal points this far up (its world Y, of 1) is one a shadow falls on. */
    private static final double MIN_FACE_UP = 0.1;
    /** How far above the entity's lowest point a face may reach and still be shaded (the far side of a slope). */
    private static final double ABOVE_FEET = 0.3;
    /** How far inside a face (ship cells) the feet may be and still stand on it: positions reach a client in steps of 1/4096. */
    private static final double IN_FACE = 0.02;
    /** The longest step (blocks a tick) that is flown, not a teleport: 640 blocks a second. */
    private static final double MAX_WAY = 32.0;
    /** The most ship cells one blob looks through on one ship (a body on a Genesis 1/16 ship sees 16x as many). */
    private static final int MAX_CELLS = 8192;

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
        net.minecraft.world.phys.Vec3 pulled = net.camacraft.camafy.compat.gravity.Gravity.pullDirection(entity);
        boolean held = pulled != null && pulled.y > -0.999;
        if (ship == null) {
            if (held) {
                // a body a gravity mod holds to a wall or a ceiling of the WORLD: its shadow is a contact shadow at its
                // feet along its own down, like the one on a ship's wall (the world as a ship with the identity
                // transform), not vanilla's disc on the ground under its lowest point (the owner, 2026-10-27: a shadow
                // doesn't need the sun, it is there at night and under a torch; it should be there upside down too,
                // the right size and shape)
                ship = WORLD;
            } else {
                shadowDrawn(entity, "world", blob.centreX(), blob.lowestY(), blob.centreZ(), 0.0, -1.0, 0.0, blob.longRadius(), blob.shortRadius());
                render(poseStack, buffers, entity, weight, partialTick, level, blob);
                shadowBounds(entity);
                return;
            }
        }
        if (weight <= 0.0F || blob.longRadius() <= 0.0F || blob.shortRadius() <= 0.0F) return;
        if (net.camacraft.camafy.client.CamafyClientConfig.entityShadowsAcrossShips() && !held) {
            // straight down onto the ground and every ship under the disc (a body a gravity mod holds sideways keeps
            // the one ship, along its own down)
            shadowDrawn(entity, "across", blob.centreX(), blob.lowestY(), blob.centreZ(), 0.0, -1.0, 0.0, blob.longRadius(), blob.shortRadius());
            renderAcross(poseStack, buffers, entity.level(), weight, level, blob,
                    Mth.lerp(partialTick, entity.xOld, entity.getX()),
                    Mth.lerp(partialTick, entity.yOld, entity.getY()),
                    Mth.lerp(partialTick, entity.zOld, entity.getZ()),
                    entity.getX() - entity.xOld, entity.getY() - entity.yOld, entity.getZ() - entity.zOld);
            shadowBounds(entity);
            return;
        }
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
        // a held body's contact shadow is a circle of the renderer's radius on the face its feet stand on, however
        // the face is tilted in the world (Gravity Unbound's blob stretches its long radius as the model tips in the
        // world, a sun's shadow on the ground: the owner's player on a plated ship turned by arbitrary angles had an
        // oval, 2026-10-27); the short radius is the renderer's in every blob
        float longRadius = (float) Math.min(MAX_SHIP_REACH, (sideways ? blob.shortRadius() : blob.longRadius()) / scale);
        float shortRadius = (float) Math.min(MAX_SHIP_REACH, blob.shortRadius() / scale);
        float reach = Math.max(longRadius, shortRadius);
        float depthWorld = Math.min(weight / 0.5F, Math.max(blob.longRadius(), blob.shortRadius()));
        double depth = depthWorld / scale;

        int minU = Mth.floor(cu - reach), maxU = Mth.floor(cu + reach);
        int minV = Mth.floor(cv - reach), maxV = Mth.floor(cv + reach);
        // the cells the entity's lowest point may be in, walking down along the shadow's axis: the
        // cell on the entity's side of a face it stands exactly on (vanilla's floor when down is -,
        // the cell before the boundary when down is +). Feet a hair inside the face (a mob's position is rounded on its
        // way to the client, and a tilted deck's face lies on no such step) still stand on it: asked exactly, the walk
        // began inside the deck, where there is no light, and the body had no shadow
        int firstA = step < 0 ? Mth.floor(ca + IN_FACE) : Mth.ceil(ca - IN_FACE) - 1;
        int lastA = step < 0 ? Mth.floor(ca - depth) : Mth.ceil(ca + depth) - 1;
        Vector3d downWorld = shipToWorld.transformDirection(new Vector3d(down.getStepX(), down.getStepY(), down.getStepZ())).normalize();
        shadowDrawn(entity, ship == WORLD ? "world-held" : "ship", sideways ? ex : blob.centreX(), sideways ? ey : blob.lowestY(),
                sideways ? ez : blob.centreZ(), downWorld.x, downWorld.y, downWorld.z, (float) (longRadius * scale), (float) (shortRadius * scale));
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
                    drawingQuads++;
                }
            }
        }
        shadowBounds(entity);
    }

    /** The world as a ship: the identity transform, for a held body's contact shadow on the world's own blocks. */
    private static final ShipShadowContext WORLD = new ShipShadowContext(null, new org.joml.Matrix4d(), new org.joml.Matrix4d(), 1.0);

    // ---- what was drawn, for the pack harness --------------------------------------------------------------------

    /**
     * The last shadow drawn for an entity: the path it took ({@code world}: vanilla's disc on the ground under the
     * lowest point; {@code across}: the ground and every ship under the disc; {@code ship}: a ship's blocks along the
     * body's own down; {@code world-held}: the world's blocks along the body's own down), where it was laid from
     * (world), the direction it fell along (world, unit), its radii, how many quads it put down and the world box
     * of their vertices (empty when none).
     *
     * @since 0.1.55
     */
    public record Drawn(String path, double x, double y, double z, double downX, double downY, double downZ,
                        float longRadius, float shortRadius, int quads,
                        double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    }

    private static final java.util.Map<Integer, Drawn> DRAWN = new java.util.concurrent.ConcurrentHashMap<>();
    private static Entity drawing;
    private static Drawn drawingHead;
    private static int drawingQuads;
    private static double bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ;

    /** What was last drawn for the entity with this id, or null (the pack harness). */
    @Nullable
    public static Drawn lastDrawnFor(int entityId) {
        return DRAWN.get(entityId);
    }

    private static void shadowDrawn(Entity entity, String path, double x, double y, double z, double dx, double dy, double dz,
                                    float longRadius, float shortRadius) {
        drawing = entity;
        drawingHead = new Drawn(path, x, y, z, dx, dy, dz, longRadius, shortRadius, 0, 0, 0, 0, 0, 0, 0);
        drawingQuads = 0;
        bMinX = bMinY = bMinZ = Double.POSITIVE_INFINITY;
        bMaxX = bMaxY = bMaxZ = Double.NEGATIVE_INFINITY;
    }

    /** A vertex of the shadow being drawn, in the world. */
    private static void shadowVertexAt(double x, double y, double z) {
        if (drawing == null) return;
        bMinX = Math.min(bMinX, x);
        bMinY = Math.min(bMinY, y);
        bMinZ = Math.min(bMinZ, z);
        bMaxX = Math.max(bMaxX, x);
        bMaxY = Math.max(bMaxY, y);
        bMaxZ = Math.max(bMaxZ, z);
    }

    private static void shadowBounds(Entity entity) {
        if (drawing != entity || drawingHead == null) return;
        Drawn h = drawingHead;
        boolean any = drawingQuads > 0;
        DRAWN.put(entity.getId(), new Drawn(h.path(), h.x(), h.y(), h.z(), h.downX(), h.downY(), h.downZ(), h.longRadius(), h.shortRadius(),
                drawingQuads, any ? bMinX : 0, any ? bMinY : 0, any ? bMinZ : 0, any ? bMaxX : 0, any ? bMaxY : 0, any ? bMaxZ : 0));
        if (DRAWN.size() > 4096) DRAWN.clear();
        drawing = null;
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
        shadowVertexAt(corner.x, corner.y, corner.z);
        vertex(pose, consumer, alpha, (float) (corner.x - ex), (float) (corner.y - ey), (float) (corner.z - ez), tu, tv);
    }

    /**
     * Draws the blob. {@code weight} is the shadow's strength as the dispatcher computed it (its
     * distance fade times the renderer's shadow strength); nothing is drawn for a weight of zero or
     * less, as in vanilla.
     */
    public static void render(PoseStack poseStack, MultiBufferSource buffers, Entity entity, float weight,
                              float partialTick, LevelReader level, Blob blob) {
        renderWorld(poseStack, buffers, weight, level, blob,
                Mth.lerp(partialTick, entity.xOld, entity.getX()),
                Mth.lerp(partialTick, entity.yOld, entity.getY()),
                Mth.lerp(partialTick, entity.zOld, entity.getZ()));
    }

    /**
     * Draws the blob on everything under it: the ground (as vanilla) and every face, of every ship under the disc,
     * that faces up, each laid straight down from the disc (its texture by world X and Z, its fade by the height of
     * each corner under the lowest point, vanilla's half a strength per block), so the pieces join into one shadow.
     * The quads are relative to ({@code ex}, {@code ey}, {@code ez}), the pose's origin.
     *
     * @since 0.1.36
     */
    public static void renderAcross(PoseStack poseStack, MultiBufferSource buffers, net.minecraft.world.level.Level world,
                                    float weight, LevelReader level, Blob blob, double ex, double ey, double ez) {
        renderAcross(poseStack, buffers, world, weight, level, blob, ex, ey, ez, 0.0, 0.0, 0.0);
    }

    /**
     * As above for a body that moved by ({@code mx}, {@code my}, {@code mz}) this tick. A ship is looked up by the bounds it
     * has at the end of the tick, and drawn, as the body is, somewhere on the way there: on a ship doing sixty blocks a
     * second a rider near its stern was drawn past the end of those bounds in the first frames of every tick, no ship was
     * found under the disc and the shadow blinked. The bounds are asked along the whole way; the faces are found where the
     * ship is drawn, as before.
     *
     * @since 0.1.168
     */
    public static void renderAcross(PoseStack poseStack, MultiBufferSource buffers, net.minecraft.world.level.Level world,
                                    float weight, LevelReader level, Blob blob, double ex, double ey, double ez,
                                    double mx, double my, double mz) {
        if (weight <= 0.0F || blob.longRadius() <= 0.0F || blob.shortRadius() <= 0.0F) return;
        renderWorld(poseStack, buffers, weight, level, blob, ex, ey, ez);
        float reach = Math.max(blob.longRadius(), blob.shortRadius());
        float depth = Math.min(weight / 0.5F, reach);
        AABB under = new AABB(blob.centreX() - reach, blob.lowestY() - depth - 0.01, blob.centreZ() - reach,
                blob.centreX() + reach, blob.lowestY() + ABOVE_FEET, blob.centreZ() + reach);
        for (ShipShadowContext ship : ShipShadows.shipsIn(world, under.inflate(way(mx), way(my), way(mz)))) {
            renderOnFaces(poseStack, buffers, weight, level, blob, ship, under, depth, ex, ey, ez);
        }
    }

    /**
     * A seated body's shadow, from where Valkyrien Skies draws it ({@link net.camacraft.camafy.compat.vs.ShipEntities#drawnPose}):
     * the pose VS turned with the ship is turned back, and a round blob of {@code radius} is drawn straight down from
     * the drawn feet onto the ground and every ship under it.
     *
     * @since 0.1.36
     */
    public static void renderDrawnAt(PoseStack poseStack, MultiBufferSource buffers, Entity entity, float weight,
                                     LevelReader level, float radius, net.camacraft.camafy.compat.vs.ShipEntities.DrawnPose drawn) {
        if (weight <= 0.0F || radius <= 0.0F) return;
        if (entity instanceof Mob mob && mob.isBaby()) radius *= 0.5F;
        poseStack.pushPose();
        // VS's pose is origin * rotation * scale (MixinEntityRenderDispatcher): undo the scale, then the rotation
        org.joml.Vector3f s = drawn.scale();
        if (Math.abs(s.x()) > 1.0E-6F && Math.abs(s.y()) > 1.0E-6F && Math.abs(s.z()) > 1.0E-6F) {
            poseStack.scale(1.0F / s.x(), 1.0F / s.y(), 1.0F / s.z());
        }
        poseStack.mulPose(new org.joml.Quaternionf(drawn.rotation()).conjugate());
        net.minecraft.world.phys.Vec3 at = drawn.origin();
        lastDrawnAt = at;
        Blob blob = new Blob(at.x, at.z, at.y, 1.0, 0.0, radius, radius);
        if (net.camacraft.camafy.client.CamafyClientConfig.entityShadowsAcrossShips()) {
            renderAcross(poseStack, buffers, entity.level(), weight, level, blob, at.x, at.y, at.z,
                    entity.getX() - entity.xOld, entity.getY() - entity.yOld, entity.getZ() - entity.zOld);
        } else {
            renderWorld(poseStack, buffers, weight, level, blob, at.x, at.y, at.z);
        }
        poseStack.popPose();
    }

    /** Where the last seated shadow was drawn from (world; the pack harness), or null. */
    @Nullable
    private static volatile net.minecraft.world.phys.Vec3 lastDrawnAt;

    /**
     * Where {@link #renderDrawnAt} last drew a seated body's shadow from (world), or null (the pack harness).
     *
     * @since 0.1.36
     */
    @Nullable
    public static net.minecraft.world.phys.Vec3 lastDrawnAt() {
        return lastDrawnAt;
    }

    /**
     * The blob on one ship's faces under it (see {@link #renderAcross}): every full block of the ship in the volume
     * the shadow falls in, each of its faces that faces up and isn't covered by a full block of the ship, lit above 3
     * on its open side (vanilla's ground rules), drawn where the ship draws it.
     */
    private static void renderOnFaces(PoseStack poseStack, MultiBufferSource buffers, float weight, LevelReader level,
                                      Blob blob, ShipShadowContext ship, AABB under, float depth,
                                      double ex, double ey, double ez) {
        Matrix4dc worldToShip = ship.worldToShip();
        Matrix4dc shipToWorld = ship.shipToWorld();
        // the volume's eight corners in ship space, and the cells they span
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        Vector3d c = new Vector3d();
        for (int i = 0; i < 8; i++) {
            c.set((i & 1) == 0 ? under.minX : under.maxX, (i & 2) == 0 ? under.minY : under.maxY, (i & 4) == 0 ? under.minZ : under.maxZ);
            worldToShip.transformPosition(c);
            minX = Math.min(minX, c.x);
            minY = Math.min(minY, c.y);
            minZ = Math.min(minZ, c.z);
            maxX = Math.max(maxX, c.x);
            maxY = Math.max(maxY, c.y);
            maxZ = Math.max(maxZ, c.z);
        }
        int x0 = Mth.floor(minX), y0 = Mth.floor(minY), z0 = Mth.floor(minZ);
        int x1 = Mth.floor(maxX), y1 = Mth.floor(maxY), z1 = Mth.floor(maxZ);
        long cells = (long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        if (cells <= 0 || cells > MAX_CELLS) return;
        double cx = blob.centreX(), cz = blob.centreZ(), lowY = blob.lowestY();
        double perpX = -blob.longZ(), perpZ = blob.longX();
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer consumer = buffers.getBuffer(SHADOW_RENDER_TYPE);
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos open = new BlockPos.MutableBlockPos();
        Vector3d normal = new Vector3d();
        double[][] corners = new double[4][3];
        float[] alphas = new float[4];
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    cell.set(x, y, z);
                    BlockState state = level.getBlockState(cell);
                    if (state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE) continue;
                    if (!state.isCollisionShapeFullBlock(level, cell)) continue;
                    for (Direction face : Direction.values()) {
                        shipToWorld.transformDirection(normal.set(face.getStepX(), face.getStepY(), face.getStepZ()));
                        double length = normal.length();
                        if (length < 1.0E-9 || normal.y / length < MIN_FACE_UP) continue;
                        open.setWithOffset(cell, face);
                        BlockState cover = level.getBlockState(open);
                        if (!cover.isAir() && cover.getRenderShape() != RenderShape.INVISIBLE
                                && cover.isCollisionShapeFullBlock(level, open)) continue;
                        int light = level.getMaxLocalRawBrightness(open);
                        if (light <= 3) continue;
                        float brightness = LightTexture.getBrightness(level.dimensionType(), light);
                        faceCorners(face, x, y, z, shipToWorld, c, corners);
                        boolean any = false, tooDeep = true;
                        for (int i = 0; i < 4; i++) {
                            double below = lowY - corners[i][1];
                            if (below <= depth + 1.0E-3) tooDeep = false;
                            float alpha = weight - (float) Math.max(0.0, below) * 0.5F;
                            float quad = alpha * 0.5F * brightness;
                            alphas[i] = quad <= 0.0F ? 0.0F : Math.min(1.0F, quad);
                            if (alphas[i] > 0.0F && corners[i][1] <= lowY + ABOVE_FEET) any = true;
                        }
                        if (!any || tooDeep) continue;
                        // wind the quad the way its face points (the vertex order vanilla's up faces have)
                        double ax = corners[1][0] - corners[0][0], ay = corners[1][1] - corners[0][1], az = corners[1][2] - corners[0][2];
                        double bx = corners[2][0] - corners[1][0], by = corners[2][1] - corners[1][1], bz = corners[2][2] - corners[1][2];
                        double wind = (ay * bz - az * by) * normal.x + (az * bx - ax * bz) * normal.y + (ax * by - ay * bx) * normal.z;
                        for (int k = 0; k < 4; k++) {
                            int i = wind >= 0.0 ? k : 3 - k;
                            double[] p = corners[i];
                            shadowVertexAt(p[0], p[1], p[2]);
                            vertex(pose, consumer, alphas[i], (float) (p[0] - ex), (float) (p[1] - ey), (float) (p[2] - ez),
                                    along(p[0], p[2], cx, cz, blob.longX(), blob.longZ(), blob.longRadius()),
                                    along(p[0], p[2], cx, cz, perpX, perpZ, blob.shortRadius()));
                        }
                        ShipShadows.entityQuadsOnShips++;
                        drawingQuads++;
                        ShipShadows.ENTITY_SHADOW_SHIPS.add(ship.ship().id());
                    }
                }
            }
        }
    }

    /** How far along one axis a body's ship may be from the bounds it is looked up by: this tick's step, a teleport aside. */
    private static double way(double step) {
        double d = Math.abs(step);
        return d <= MAX_WAY ? d : 0.0;
    }

    /** The four corners (world, where the ship draws them) of {@code face} of the ship cell (x, y, z), in a loop. */
    private static void faceCorners(Direction face, int x, int y, int z, Matrix4dc shipToWorld, Vector3d scratch, double[][] out) {
        Direction.Axis a = face.getAxis();
        Direction.Axis[] plane = otherAxes(a);
        double at = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 : 0.0;
        int[] base = {x, y, z};
        double[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            double[] xyz = new double[3];
            xyz[a.ordinal()] = base[a.ordinal()] + at;
            xyz[plane[0].ordinal()] = base[plane[0].ordinal()] + uv[i][0];
            xyz[plane[1].ordinal()] = base[plane[1].ordinal()] + uv[i][1];
            shipToWorld.transformPosition(scratch.set(xyz[0], xyz[1], xyz[2]));
            out[i][0] = scratch.x;
            out[i][1] = scratch.y;
            out[i][2] = scratch.z;
        }
    }

    /** The world half of {@link #render}, its quads relative to ({@code ex}, {@code ey}, {@code ez}). */
    static void renderWorld(PoseStack poseStack, MultiBufferSource buffers, float weight, LevelReader level, Blob blob,
                            double ex, double ey, double ez) {
        if (weight <= 0.0F || blob.longRadius() <= 0.0F || blob.shortRadius() <= 0.0F) return;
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
        shadowVertexAt(x0, top, z0);
        shadowVertexAt(x1, top, z1);
        drawingQuads++;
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
