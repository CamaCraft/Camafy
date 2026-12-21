package net.camacraft.camafy.client.restraint;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.restraint.BoundPlayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;

/**
 * The chain from a led bound player's hands to the hand that holds it (0.1.158, {@link BoundPlayers}): drawn after
 * entities, one batch, as vanilla draws a chain block: two crossed strips of the chain block's own texture, its links
 * repeating along the chain, lit as a block is where each of its points lies (the packed light the game gives that
 * block, never taken apart and put together again: under Colorful Lighting it carries the light's colour), with the
 * sun's shading by the strips' facing. The shader colour is set to white first: a draw before it at this stage may
 * leave it otherwise.
 * The sag is the chain's slack (its length less the distance), and a little more for its weight. Chains further than
 * 64 blocks from the camera are not drawn. Render thread.
 */
final class BoundChain {
    private static final int SEGMENTS = 24;
    /** Half the chain's width: half a chain block's (3 of 16 pixels across). */
    private static final double HALF_WIDTH = 3.0 / 16.0 / 4.0;
    /** One repeat of the texture's links along the chain, at the chain's own scale (16 pixels long, 3 wide). */
    private static final double TILE = HALF_WIDTH * 2.0 * 16.0 / 3.0;
    private static final double MAX_DISTANCE_SQR = 64.0 * 64.0;
    private static final ResourceLocation TEXTURE = new ResourceLocation("minecraft", "textures/block/chain.png");

    private BoundChain() {}

    static void render(PoseStack poseStack, Vec3 cam, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        MultiBufferSource.BufferSource buffers = null;
        VertexConsumer out = null;
        RenderType type = RenderType.entityCutoutNoCull(TEXTURE);
        PoseStack.Pose last = poseStack.last();
        for (Map.Entry<UUID, BoundPlayers.Binding> en : BoundPlayers.onClient().entrySet()) {
            BoundPlayers.Binding b = en.getValue();
            if (!b.led()) continue;
            Player player = level.getPlayerByUUID(en.getKey());
            if (player == null || player.isRemoved()) continue;
            Entity holder = BoundPlayers.holder(player, b);
            if (holder == null || holder.isRemoved() || holder.level() != level) continue;
            Vec3 a = Ships.toWorld(level, cuffs(player, b, partialTick));
            Vec3 h = Ships.toWorld(level, holder.getRopeHoldPosition(partialTick));
            if (a.distanceToSqr(cam) > MAX_DISTANCE_SQR && h.distanceToSqr(cam) > MAX_DISTANCE_SQR) continue;
            if (a.distanceToSqr(h) > ClientBoundPlayers.TOO_FAR * ClientBoundPlayers.TOO_FAR) continue;
            if (out == null) {
                buffers = mc.renderBuffers().bufferSource();
                out = buffers.getBuffer(type);
            }
            draw(level, out, last, a, h, cam, b.length());
        }
        if (buffers != null) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            buffers.endBatch(type);
        }
    }

    /** Where the chain leaves the cuffs: the small of the back, or the belt in front. */
    static Vec3 cuffs(Player player, BoundPlayers.Binding b, float partialTick) {
        Vec3 base = player.getPosition(partialTick);
        float yaw = Mth.lerp(partialTick, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yaw), fz = Mth.cos(yaw);
        boolean behind = b.hands() == BoundPlayers.Hands.BEHIND;
        double out = behind ? -0.3 : 0.32;
        double up = player.getBbHeight() * (behind ? 0.42 : 0.47);
        return base.add(fx * out, up, fz * out);
    }

    /** The chain from {@code a} to {@code h} (world positions), drawn relative to the camera at {@code cam}. */
    private static void draw(ClientLevel level, VertexConsumer out, PoseStack.Pose pose, Vec3 aWorld, Vec3 hWorld, Vec3 cam,
                             double length) {
        Vec3 a = aWorld.subtract(cam);
        Vec3 d = hWorld.subtract(aWorld);
        double dist = d.length();
        if (dist < 1.0e-3) return;
        double sag = Math.min(1.5, Math.max(0.0, length - dist) * 0.45 + dist * 0.03);
        int[] light = new int[SEGMENTS + 1];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= SEGMENTS; i++) {
            Vec3 p = point(aWorld, d, sag, (double) i / SEGMENTS);
            at.set(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z));
            // a point sunk into a solid block takes the light above it, as the chain's visible edge there shows
            if (level.getBlockState(at).isSolidRender(level, at)) at.move(0, 1, 0);
            light[i] = LevelRenderer.getLightColor(level, at);
        }
        // as a chain block: one strip level across the chain, one standing across it, each with its own links
        Vec3 dir = d.scale(1.0 / dist);
        Vec3 side = new Vec3(-dir.z, 0.0, dir.x);
        if (side.lengthSqr() < 1.0e-6) side = new Vec3(1.0, 0.0, 0.0);
        side = side.normalize();
        Vec3 upAcross = dir.cross(side).normalize();
        strip(out, pose, a, d, sag, side, upAcross, 0.0F, light);
        strip(out, pose, a, d, sag, upAcross, side, 3.0F / 16.0F, light);
    }

    /** One strip {@code across} wide (unit vector), facing {@code facing}, the texture's 3-pixel column from {@code u0}. */
    private static void strip(VertexConsumer out, PoseStack.Pose pose, Vec3 a, Vec3 d, double sag, Vec3 across, Vec3 facing,
                              float u0, int[] light) {
        Vec3 w = across.scale(HALF_WIDTH);
        float u1 = u0 + 3.0F / 16.0F;
        Vec3 prev = point(a, d, sag, 0.0);
        double run = 0.0;
        for (int i = 1; i <= SEGMENTS; i++) {
            double t = (double) i / SEGMENTS;
            Vec3 next = point(a, d, sag, t);
            double step = next.distanceTo(prev);
            float v0 = (float) (run / TILE), v1 = (float) ((run + step) / TILE);
            int l0 = light[i - 1], l1 = light[i];
            vertex(out, pose, prev.add(w), u0, v0, l0, facing);
            vertex(out, pose, prev.subtract(w), u1, v0, l0, facing);
            vertex(out, pose, next.subtract(w), u1, v1, l1, facing);
            vertex(out, pose, next.add(w), u0, v1, l1, facing);
            run += step;
            prev = next;
        }
    }

    private static Vec3 point(Vec3 a, Vec3 d, double sag, double t) {
        return new Vec3(a.x + d.x * t, a.y + d.y * t - 4.0 * t * (1.0 - t) * sag, a.z + d.z * t);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, Vec3 p, float u, float v, int light, Vec3 n) {
        out.vertex(pose.pose(), (float) p.x, (float) p.y, (float) p.z).color(1.0F, 1.0F, 1.0F, 1.0F).uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(), (float) n.x, (float) n.y, (float) n.z).endVertex();
    }
}
