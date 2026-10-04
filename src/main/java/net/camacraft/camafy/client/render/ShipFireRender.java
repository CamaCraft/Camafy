package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
 * is covered in the flames vanilla draws over a burning entity ({@code EntityRenderDispatcher.renderFlame}: the two
 * fire textures in a stack of camera-facing quads, full bright). A ship isn't one small box, so it gets one such
 * flame per square of its burning top: its flammable blocks are seen from above (along the ship axis nearest world
 * up), the topmost flammable block of each column counts, and the columns are taken together in squares two
 * blocks across (four, eight... if that would make more than {@value #MAX_FLAMES} flames), each square's flame
 * standing on its blocks' top faces, as wide as the square and a little taller than wide. The flames stand
 * upright (fire rises) however the ship is turned, and follow its drawn pose.
 *
 * <p>The burning ships come from the server ({@link ShipFireNet}); one the server stops mentioning goes out after
 * three seconds at most. The squares are worked out again every two seconds, or when the ship turns onto another
 * face. Ships further than {@value #RANGE} blocks draw nothing.
 *
 * @since 0.1.28
 */
public final class ShipFireRender {
    /** Flames one ship may draw at most. */
    public static final int MAX_FLAMES = 128;
    private static final double RANGE = 128.0;
    private static final long FORGET_MILLIS = 3000L;
    private static final long REBUILD_MILLIS = 2000L;

    /** Burning ship id -> when to forget it (client millis). */
    private static final Long2LongOpenHashMap BURNING = new Long2LongOpenHashMap();
    private static final Long2ObjectOpenHashMap<Tops> TOPS = new Long2ObjectOpenHashMap<>();
    private static long lastPassNanos;
    private static int lastFlames;
    private static ClientLevel lastLevel;

    private ShipFireRender() {}

    public static void bootstrap(IEventBus forgeBus) {
        forgeBus.addListener(ShipFireRender::onRenderStage);
        ShipFireNet.setClientSink(ShipFireRender::received);
    }

    /** Whether this client draws the ship as burning. */
    public static boolean burning(long shipId) {
        synchronized (BURNING) {
            return BURNING.containsKey(shipId) && BURNING.get(shipId) > net.minecraft.Util.getMillis();
        }
    }

    /** Nanoseconds the last frame's flames took (for the harness). */
    public static long lastPassNanos() {
        return lastPassNanos;
    }

    /** Flames drawn last frame, all ships together. */
    public static int lastFlames() {
        return lastFlames;
    }

    private static void received(long[] ids) {
        long until = net.minecraft.Util.getMillis() + FORGET_MILLIS;
        synchronized (BURNING) {
            BURNING.clear();
            for (long id : ids) BURNING.put(id, until);
        }
    }

    private static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        lastFlames = 0;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            TOPS.clear();
            synchronized (BURNING) {
                BURNING.clear();
            }
            lastLevel = level;
        }
        if (level == null || !Ships.available()) return;
        long millis = net.minecraft.Util.getMillis();
        LongOpenHashSet ids = new LongOpenHashSet();
        synchronized (BURNING) {
            BURNING.long2LongEntrySet().removeIf(e -> e.getLongValue() <= millis);
            ids.addAll(BURNING.keySet());
        }
        if (ids.isEmpty()) {
            TOPS.clear();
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
        for (long id : ids) {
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
                Tops tops = TOPS.get(id);
                if (tops == null || tops.up != up || millis - tops.built > REBUILD_MILLIS) {
                    tops = Tops.of(ship, up, millis);
                    TOPS.put(id, tops);
                }
                double scale = ship.scale(ShipRef.Pose.RENDER);
                float width = (float) (tops.square * scale);
                float height = (float) ((0.9 + 0.3 * tops.square) * scale);
                Vector3d p = new Vector3d();
                for (int i = 0; i < tops.count; i++) {
                    p.set(tops.anchors[3 * i], tops.anchors[3 * i + 1], tops.anchors[3 * i + 2]);
                    toWorld.transformPosition(p);
                    flame(stack, consumer, p.x - camera.x, p.y - camera.y, p.z - camera.z, width, height, cameraYRot, fire0, fire1);
                    lastFlames++;
                }
            } catch (RuntimeException ignored) {
                // a ship half unloaded this frame: no flames for it this frame
            }
        }
        buffers.endBatch(Sheets.cutoutBlockSheet());
        TOPS.keySet().removeIf(id -> !ids.contains(id));
        lastPassNanos = System.nanoTime() - started;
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

    /** One entity-style flame: vanilla's stack of camera-facing quads, {@code width} wide, standing on (x, y, z). */
    private static void flame(PoseStack stack, VertexConsumer consumer, double x, double y, double z, float width, float height,
                              float cameraYRot, TextureAtlasSprite fire0, TextureAtlasSprite fire1) {
        stack.pushPose();
        stack.translate(x, y, z);
        float f = width * 1.4F;
        stack.scale(f, f, f);
        float half = 0.5F;
        float remaining = height / f;
        float rise = 0.0F;
        stack.mulPose(Axis.YP.rotationDegrees(-cameraYRot));
        stack.translate(0.0F, 0.0F, -0.3F + (int) remaining * 0.02F);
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
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z, float u, float v) {
        consumer.vertex(pose.pose(), x, y, z).color(255, 255, 255, 255).uv(u, v).overlayCoords(0, 10).uv2(240)
                .normal(pose.normal(), 0.0F, 1.0F, 0.0F).endVertex();
    }

    /** Where a ship's flames stand (ship space): one per square of the top of its flammable blocks. */
    private record Tops(Direction up, int square, double[] anchors, int count, long built) {
        static Tops of(ShipRef ship, Direction up, long millis) {
            // the topmost flammable block of each column along the up axis
            Direction.Axis axis = up.getAxis();
            int sign = up.getAxisDirection().getStep();
            Long2ObjectOpenHashMap<int[]> columns = new Long2ObjectOpenHashMap<>();
            ship.forEachBlock(s -> ShipFire.flammability(s) > 0, (pos, state) -> {
                int h = axis.choose(pos.getX(), pos.getY(), pos.getZ()) * sign;
                int a = axis == Direction.Axis.X ? pos.getY() : pos.getX();
                int b = axis == Direction.Axis.Z ? pos.getY() : pos.getZ();
                long key = ((long) a << 32) ^ (b & 0xFFFFFFFFL);
                int[] best = columns.get(key);
                if (best == null || h > best[0]) columns.put(key, new int[]{h, pos.getX(), pos.getY(), pos.getZ()});
            });
            int square = 2;
            List<double[]> anchors;
            while (true) {
                Long2ObjectOpenHashMap<double[]> squares = new Long2ObjectOpenHashMap<>();
                for (Long2ObjectOpenHashMap.Entry<int[]> e : columns.long2ObjectEntrySet()) {
                    int a = (int) (e.getLongKey() >> 32), b = (int) e.getLongKey();
                    long key = ((long) Math.floorDiv(a, square) << 32) ^ (Math.floorDiv(b, square) & 0xFFFFFFFFL);
                    int[] top = e.getValue();
                    double[] sum = squares.computeIfAbsent(key, k -> new double[4]);
                    // the top face's centre of the column's topmost flammable block
                    sum[0] += top[1] + 0.5 + 0.5 * up.getStepX();
                    sum[1] += top[2] + 0.5 + 0.5 * up.getStepY();
                    sum[2] += top[3] + 0.5 + 0.5 * up.getStepZ();
                    sum[3] += 1.0;
                }
                if (squares.size() <= MAX_FLAMES || square >= 64) {
                    anchors = new ArrayList<>(squares.size());
                    for (double[] sum : squares.values()) {
                        anchors.add(new double[]{sum[0] / sum[3], sum[1] / sum[3], sum[2] / sum[3]});
                    }
                    break;
                }
                square *= 2;
            }
            int count = Math.min(anchors.size(), MAX_FLAMES);
            double[] flat = new double[3 * count];
            for (int i = 0; i < count; i++) {
                double[] q = anchors.get(i);
                flat[3 * i] = q[0];
                flat[3 * i + 1] = q[1];
                flat[3 * i + 2] = q[2];
            }
            return new Tops(up, square, flat, count, millis);
        }
    }
}
