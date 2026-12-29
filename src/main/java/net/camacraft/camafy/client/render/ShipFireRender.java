package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.compat.vs.ShipFire;
import net.camacraft.camafy.compat.vs.ShipFireNet;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Burning ships, drawn ({@link ShipFire}, {@code valkyrienSkies.shipsCatchFire}): a ship the server says is on fire
 * is drawn in the flames vanilla draws on a burning entity ({@code EntityRenderDispatcher.renderFlame}: the two
 * fire textures in a stack of camera-facing quads, full bright). As on an entity, a flame stands at the foot of what
 * burns and rises through it, not on top of it: the ship's blocks that can burn (its flammable ones; all its solid
 * ones when it is a fuel's coat that burns) are taken in columns along the ship axis nearest world up, the columns
 * in squares two blocks across (four, eight... if that would make more than {@value #MAX_FLAMES} flames), and each
 * square's flame stands at the underside of its lowest block, as wide as its columns lie (a single column: one
 * block) and as tall as the square's blocks reach (and, like an entity's, a good deal past their top), just in
 * front of them as seen from the camera.
 * The flames stand upright (fire rises) however the ship is turned, and follow its drawn pose.
 *
 * <p>Only the ship's burning parts are drawn in flames: the server sends where each started, how far it reaches
 * and how fast it grows ({@link ShipFireNet}), and a square burns once a part reaches one of its blocks, so the fire
 * is seen spreading over the ship from where it caught. A ship the server stops mentioning goes out after three
 * seconds at most. The squares are worked out again every two seconds, or when the ship turns onto another face.
 * Ships further than {@value #RANGE} blocks draw nothing.
 *
 * @since 0.1.28 (flames at the foot of the burning part, burning parts: 0.1.33)
 */
public final class ShipFireRender {
    /** Flames one ship may draw at most. */
    public static final int MAX_FLAMES = 128;
    private static final double RANGE = 128.0;
    private static final long FORGET_MILLIS = 3000L;
    private static final long REBUILD_MILLIS = 2000L;
    /** A flame whose quad would stand nearer than this in front of the camera, the camera in it, isn't drawn (blocks). */
    private static final double NEAR = 0.75;

    /** What the server last said of one burning ship, and when (client millis). */
    private record Burn(ShipFireNet.Ship ship, long at) {
        /** A burning part's radius now: what was sent, grown since (20 ticks a second). */
        float radius(int part, long millis) {
            return ship.radii()[part] + ship.rates()[part] * (millis - at) / 50.0F;
        }
    }

    private static final Long2ObjectOpenHashMap<Burn> BURNING = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<Squares> SQUARES = new Long2ObjectOpenHashMap<>();
    private static long lastPassNanos;
    private static int lastFlames;
    private static double lastFlameFootBelowTop = Double.NaN;
    private static ClientLevel lastLevel;

    private ShipFireRender() {}

    public static void bootstrap(IEventBus forgeBus) {
        forgeBus.addListener(ShipFireRender::onRenderStage);
        ShipFireNet.setClientSink(ShipFireRender::received);
    }

    /** Whether this client draws the ship as burning. */
    public static boolean burning(long shipId) {
        synchronized (BURNING) {
            Burn burn = BURNING.get(shipId);
            return burn != null && burn.at + FORGET_MILLIS > net.minecraft.Util.getMillis();
        }
    }

    /** Burning parts this client knows of the ship (0 for one that isn't burning, or burns all over). */
    public static int burningParts(long shipId) {
        synchronized (BURNING) {
            Burn burn = BURNING.get(shipId);
            return burn == null ? 0 : burn.ship.blocks().length;
        }
    }

    /**
     * A ship's burning parts now, as this client knows them: each one's block (shipyard) and radius, flattened as
     * {@code x, y, z, radius}. Empty for a ship that isn't burning or burns all over.
     *
     * @since 0.1.169
     */
    public static double[] parts(long shipId) {
        Burn burn;
        synchronized (BURNING) {
            burn = BURNING.get(shipId);
        }
        if (burn == null || burn.ship.whole()) return new double[0];
        long millis = net.minecraft.Util.getMillis();
        long[] blocks = burn.ship.blocks();
        double[] out = new double[4 * blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            out[4 * i] = BlockPos.getX(blocks[i]);
            out[4 * i + 1] = BlockPos.getY(blocks[i]);
            out[4 * i + 2] = BlockPos.getZ(blocks[i]);
            out[4 * i + 3] = burn.radius(i, millis);
        }
        return out;
    }

    /** Nanoseconds the last frame's flames took (for tests). */
    public static long lastPassNanos() {
        return lastPassNanos;
    }

    /** Flames drawn last frame, all ships together. */
    public static int lastFlames() {
        return lastFlames;
    }

    /**
     * Of the flames drawn last frame, how far (blocks, world) the lowest-standing one's foot was below the top of
     * its square's blocks: a flame at the foot of a one-block deck reads 1, one standing on the deck would read 0
     * (for tests; NaN when none was drawn).
     */
    public static double lastFlameFootBelowTop() {
        return lastFlameFootBelowTop;
    }

    /**
     * A ship's flames in the last frame (for tests): how many were drawn, how far the lowest foot stood above
     * the bottom of the ship's world box, and how far the highest foot stood below its top (blocks, world). A flame
     * standing on top of the ship would read 0 there; empty when the ship drew none.
     */
    public static double[] lastFlameFeet(long shipId) {
        Squares squares = SQUARES.get(shipId);
        return squares == null || squares.seen[0] == 0.0 ? new double[0] : squares.seen.clone();
    }

    private static void received(List<ShipFireNet.Ship> ships) {
        long now = net.minecraft.Util.getMillis();
        synchronized (BURNING) {
            BURNING.clear();
            for (ShipFireNet.Ship ship : ships) BURNING.put(ship.id(), new Burn(ship, now));
        }
    }

    private static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        lastFlames = 0;
        lastFlameFootBelowTop = Double.NaN;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            SQUARES.clear();
            synchronized (BURNING) {
                BURNING.clear();
            }
            lastLevel = level;
        }
        if (level == null || !Ships.available()) return;
        long millis = net.minecraft.Util.getMillis();
        List<Burn> burns;
        synchronized (BURNING) {
            BURNING.long2ObjectEntrySet().removeIf((Long2ObjectMap.Entry<Burn> e) -> e.getValue().at + FORGET_MILLIS <= millis);
            burns = new ArrayList<>(BURNING.values());
        }
        if (burns.isEmpty()) {
            SQUARES.clear();
            return;
        }
        long started = System.nanoTime();
        Vec3 camera = event.getCamera().getPosition();
        float cameraYRot = event.getCamera().getYRot();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(Sheets.cutoutBlockSheet());
        TextureAtlasSprite fire0 = ModelBakery.FIRE_0.sprite();
        TextureAtlasSprite fire1 = ModelBakery.FIRE_1.sprite();
        PoseStack stack = event.getPoseStack();
        for (Burn burn : burns) {
            long id = burn.ship.id();
            ShipRef ship = Ships.byId(level, id);
            if (ship == null) continue;
            try {
                AABB box = ship.worldAabb();
                if (box == null) continue;
                double dx = Math.max(0.0, Math.max(box.minX - camera.x, camera.x - box.maxX));
                double dy = Math.max(0.0, Math.max(box.minY - camera.y, camera.y - box.maxY));
                double dz = Math.max(0.0, Math.max(box.minZ - camera.z, camera.z - box.maxZ));
                if (dx * dx + dy * dy + dz * dz > RANGE * RANGE) continue;
                Matrix4d toWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
                if (toWorld == null) continue;
                Direction up = upAxis(ship);
                Squares squares = SQUARES.get(id);
                if (squares == null || squares.up != up || squares.coat != burn.ship.coat() || millis - squares.built > REBUILD_MILLIS) {
                    squares = Squares.of(ship, up, burn.ship.coat(), millis);
                    SQUARES.put(id, squares);
                }
                double scale = ship.scale(ShipRef.Pose.RENDER);
                Vector3d p = new Vector3d();
                squares.seen[0] = 0.0;
                squares.seen[1] = Double.MAX_VALUE;
                squares.seen[2] = Double.MAX_VALUE;
                for (int i = 0; i < squares.count; i++) {
                    if (!burns(burn, squares, i, millis)) continue;
                    p.set(squares.feet[3 * i], squares.feet[3 * i + 1], squares.feet[3 * i + 2]);
                    toWorld.transformPosition(p);
                    float width = (float) (squares.widths[i] * scale);
                    float height = (float) (squares.heights[i] * scale);
                    if (!flame(stack, consumer, p.x - camera.x, p.y - camera.y, p.z - camera.z, width, height, cameraYRot, fire0, fire1)) continue;
                    lastFlames++;
                    squares.seen[0]++;
                    squares.seen[1] = Math.min(squares.seen[1], p.y - box.minY);
                    squares.seen[2] = Math.min(squares.seen[2], box.maxY - p.y);
                    if (Double.isNaN(lastFlameFootBelowTop) || height > lastFlameFootBelowTop) lastFlameFootBelowTop = height;
                }
            } catch (RuntimeException ignored) {
                // a ship half unloaded this frame: no flames for it this frame
            }
        }
        buffers.endBatch(Sheets.cutoutBlockSheet());
        LongSetOf ids = new LongSetOf(burns);
        SQUARES.keySet().removeIf((java.util.function.LongPredicate) id -> !ids.contains(id));
        lastPassNanos = System.nanoTime() - started;
    }

    /** The ids of a list of burns (a handful: a linear look is the cheapest set). */
    private record LongSetOf(List<Burn> burns) {
        boolean contains(long id) {
            for (Burn burn : burns) {
                if (burn.ship.id() == id) return true;
            }
            return false;
        }
    }

    /** Whether a burning part reaches the square's blocks (their box in ship block coordinates). */
    private static boolean burns(Burn burn, Squares squares, int i, long millis) {
        ShipFireNet.Ship ship = burn.ship;
        if (ship.whole()) return true;
        long[] blocks = ship.blocks();
        for (int k = 0; k < blocks.length; k++) {
            int x = BlockPos.getX(blocks[k]), y = BlockPos.getY(blocks[k]), z = BlockPos.getZ(blocks[k]);
            int dx = Math.max(0, Math.max(squares.boxes[6 * i] - x, x - squares.boxes[6 * i + 3]));
            int dy = Math.max(0, Math.max(squares.boxes[6 * i + 1] - y, y - squares.boxes[6 * i + 4]));
            int dz = Math.max(0, Math.max(squares.boxes[6 * i + 2] - z, z - squares.boxes[6 * i + 5]));
            float r = burn.radius(k, millis);
            if (dx * dx + dy * dy + dz * dz <= r * r) return true;
        }
        return false;
    }

    /** The ship's direction (in its own frame) that points most nearly world up. */
    private static Direction upAxis(ShipRef ship) {
        Direction best = Direction.UP;
        double bestY = -2.0;
        for (Direction d : Direction.values()) {
            Vec3 w = ship.dirToWorld(new Vec3(d.getStepX(), d.getStepY(), d.getStepZ()));
            if (w != null && w.y > bestY) {
                bestY = w.y;
                best = d;
            }
        }
        return best;
    }

    /**
     * One entity-style flame: vanilla's stack of camera-facing quads, {@code width} wide, its foot at (x, y, z) and
     * rising through {@code height} (and past it, as an entity's does). It stands nearer the camera than vanilla's
     * (0.52 against 0.3 of its width): a block column is as wide as its box, where an entity's model is slimmer.
     * False (nothing drawn) for a flame the camera stands in.
     */
    private static boolean flame(PoseStack stack, VertexConsumer consumer, double x, double y, double z, float width, float height,
                              float cameraYRot, TextureAtlasSprite fire0, TextureAtlasSprite fire1) {
        float f = width * 1.4F;
        // a flame the camera stands in isn't drawn: its quad, set towards the camera, would be a sheet of orange
        // across the screen (a burning player sees vanilla's own fire overlay instead)
        double yaw = Math.toRadians(cameraYRot);
        double ahead = -Math.sin(yaw) * x + Math.cos(yaw) * z - 0.52 * f;
        double aside = Math.cos(yaw) * x + Math.sin(yaw) * z;
        if (ahead > -0.1 && ahead < NEAR && Math.abs(aside) < 0.5 * f + 0.3 && y < 0.5 && y + Math.max(height, 1.4F * f) > -0.5) return false;
        stack.pushPose();
        stack.translate(x, y, z);
        stack.scale(f, f, f);
        float half = 0.5F;
        float remaining = height / f;
        float rise = 0.0F;
        stack.mulPose(Axis.YP.rotationDegrees(-cameraYRot));
        stack.translate(0.0F, 0.0F, -0.52F + (int) remaining * 0.02F);
        float depth = 0.0F;
        PoseStack.Pose pose = stack.last();
        for (int i = 0; remaining > 0.0F; i++) {
            TextureAtlasSprite sprite = i % 2 == 0 ? fire0 : fire1;
            float u0 = sprite.getU0(), v0 = sprite.getV0(), u1 = sprite.getU1(), v1 = sprite.getV1();
            if (i / 2 % 2 == 0) {
                float t = u1;
                u1 = u0;
                u0 = t;
            }
            vertex(pose, consumer, half, rise, depth, u1, v1);
            vertex(pose, consumer, -half, rise, depth, u0, v1);
            vertex(pose, consumer, -half, 1.4F + rise, depth, u0, v0);
            vertex(pose, consumer, half, 1.4F + rise, depth, u1, v0);
            remaining -= 0.45F;
            rise += 0.45F;
            half *= 0.9F;
            depth += 0.03F;
        }
        stack.popPose();
        return true;
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z, float u, float v) {
        consumer.vertex(pose.pose(), x, y, z).color(255, 255, 255, 255).uv(u, v).overlayCoords(0, 10).uv2(240)
                .normal(pose.normal(), 0.0F, 1.0F, 0.0F).endVertex();
    }

    /** Whether a block can carry a flame: one that burns, or (for a burning coat) any solid one. */
    private static boolean carries(BlockState state, boolean coat) {
        if (state.isAir() || state.getBlock() instanceof BaseFireBlock) return false;
        if (ShipFire.flammability(state) > 0) return true;
        if (!coat) return false;
        try {
            return !state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * Where a ship's flames stand (ship space): one per square of the columns of its blocks that can burn. Per
     * square: the foot (the centre of the underside of its lowest block), how wide its columns lie and the height
     * its blocks reach from the foot (blocks), and their box in block coordinates (min x, y, z, max x, y, z), which
     * a burning part has to reach. {@code seen} is the last frame's {@link #lastFlameFeet}.
     */
    private record Squares(Direction up, boolean coat, int square, double[] feet, float[] widths, float[] heights, int[] boxes, int count,
                           long built, double[] seen) {
        static Squares of(ShipRef ship, Direction up, boolean coat, long millis) {
            // each column along the up axis: its lowest and highest block that can burn
            Direction.Axis axis = up.getAxis();
            int sign = up.getAxisDirection().getStep();
            Long2ObjectOpenHashMap<int[]> columns = new Long2ObjectOpenHashMap<>();
            ship.forEachBlock(s -> carries(s, coat), (pos, state) -> {
                int h = axis.choose(pos.getX(), pos.getY(), pos.getZ()) * sign;
                int a = axis == Direction.Axis.X ? pos.getY() : pos.getX();
                int b = axis == Direction.Axis.Z ? pos.getY() : pos.getZ();
                long key = ((long) a << 32) ^ (b & 0xFFFFFFFFL);
                int[] span = columns.get(key);
                if (span == null) columns.put(key, new int[]{h, h});
                else {
                    if (h < span[0]) span[0] = h;
                    if (h > span[1]) span[1] = h;
                }
            });
            int square = 2;
            List<long[]> found;
            while (true) {
                // per square: columns, sum of a, sum of b, lowest h, highest h, min a, max a, min b, max b
                Long2ObjectOpenHashMap<long[]> squares = new Long2ObjectOpenHashMap<>();
                for (Long2ObjectMap.Entry<int[]> e : columns.long2ObjectEntrySet()) {
                    int a = (int) (e.getLongKey() >> 32), b = (int) e.getLongKey();
                    long key = ((long) Math.floorDiv(a, square) << 32) ^ (Math.floorDiv(b, square) & 0xFFFFFFFFL);
                    int[] span = e.getValue();
                    long[] sum = squares.get(key);
                    if (sum == null) {
                        squares.put(key, new long[]{1, a, b, span[0], span[1], a, a, b, b});
                    } else {
                        sum[0]++;
                        sum[1] += a;
                        sum[2] += b;
                        sum[3] = Math.min(sum[3], span[0]);
                        sum[4] = Math.max(sum[4], span[1]);
                        sum[5] = Math.min(sum[5], a);
                        sum[6] = Math.max(sum[6], a);
                        sum[7] = Math.min(sum[7], b);
                        sum[8] = Math.max(sum[8], b);
                    }
                }
                if (squares.size() <= MAX_FLAMES || square >= 64) {
                    found = new ArrayList<>(squares.values());
                    break;
                }
                square *= 2;
            }
            int count = Math.min(found.size(), MAX_FLAMES);
            double[] feet = new double[3 * count];
            float[] widths = new float[count];
            float[] heights = new float[count];
            int[] boxes = new int[6 * count];
            for (int i = 0; i < count; i++) {
                long[] q = found.get(i);
                // over the middle of the square's columns, as wide as they lie (one column: one block)
                double a = (q[5] + q[6] + 1) / 2.0, b = (q[7] + q[8] + 1) / 2.0;
                widths[i] = Math.max(q[6] - q[5], q[8] - q[7]) + 1;
                int low = (int) q[3], high = (int) q[4];
                // along the up axis: the lowest block's far face from up (its underside as the ship lies now)
                int cLow = sign * low, cHigh = sign * high;
                double foot = sign > 0 ? cLow : cLow + 1.0;
                int cMin = Math.min(cLow, cHigh), cMax = Math.max(cLow, cHigh);
                switch (axis) {
                    case X -> {
                        feet[3 * i] = foot;
                        feet[3 * i + 1] = a;
                        feet[3 * i + 2] = b;
                        set(boxes, i, cMin, (int) q[5], (int) q[7], cMax, (int) q[6], (int) q[8]);
                    }
                    case Y -> {
                        feet[3 * i] = a;
                        feet[3 * i + 1] = foot;
                        feet[3 * i + 2] = b;
                        set(boxes, i, (int) q[5], cMin, (int) q[7], (int) q[6], cMax, (int) q[8]);
                    }
                    default -> {
                        feet[3 * i] = a;
                        feet[3 * i + 1] = b;
                        feet[3 * i + 2] = foot;
                        set(boxes, i, (int) q[5], (int) q[7], cMin, (int) q[6], (int) q[8], cMax);
                    }
                }
                heights[i] = high - low + 1;
            }
            return new Squares(up, coat, square, feet, widths, heights, boxes, count, millis, new double[3]);
        }

        private static void set(int[] boxes, int i, int x0, int y0, int z0, int x1, int y1, int z1) {
            boxes[6 * i] = x0;
            boxes[6 * i + 1] = y0;
            boxes[6 * i + 2] = z0;
            boxes[6 * i + 3] = x1;
            boxes[6 * i + 4] = y1;
            boxes[6 * i + 5] = z1;
        }
    }
}
