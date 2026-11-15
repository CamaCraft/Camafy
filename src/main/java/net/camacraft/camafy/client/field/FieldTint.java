package net.camacraft.camafy.client.field;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.camacraft.camafy.client.anim.AnimatedFloat;
import net.camacraft.camafy.field.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * The soft tint over the screen while the camera is on a field's wrong side (outside a zone, or inside a danger area,
 * as the field asks): the field's tint colour, faint in the middle of the screen and stronger toward the edges, coming
 * and going over a third of a second. It is a state, not a flash: steady while it lasts. Drawn as a HUD layer just
 * above the game's vignette (so under the hotbar and the rest of the HUD), hidden with the HUD (F1). The strongest
 * tint of the fields the camera is on the wrong side of wins. Off with {@code fields.screenTint} in camafy-client.toml.
 *
 * @since 0.1.100
 */
final class FieldTint {
    private static final int RAYS = 48;
    /** The share of the half-screen the clear middle reaches. */
    private static final float INNER = 0.45F;
    private static final AnimatedFloat SHOWN = new AnimatedFloat(3.0F, 3.0F);
    private static float want;
    private static int rgb = 0xA850FF;

    private FieldTint() {}

    static void snapshot(Map<String, String> out) {
        out.put("tint", String.format(Locale.ROOT, "%.3f", SHOWN.value()));
        out.put("tintWant", String.format(Locale.ROOT, "%.3f", want));
        out.put("tintColor", String.format(Locale.ROOT, "%06X", rgb));
    }

    static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        want = 0.0F;
        if (level != null && FieldsClient.enabled() && FieldClientConfig.screenTint() && !FieldsClient.FIELDS.isEmpty()) {
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            double time = level.getGameTime() + partialTick;
            for (Field f : FieldsClient.here(level)) {
                if (f.tintStrength() <= 0.0F || f.tintStrength() <= want) continue;
                boolean inside = f.contains(cam.x, cam.y, cam.z, time);
                if (inside == f.tintInside()) {
                    want = f.tintStrength();
                    rgb = f.tintColor() & 0xFFFFFF;
                }
            }
            want *= FieldClientConfig.opacity();
        }
        float shown = SHOWN.update(want);
        if (shown < 0.004F) return;
        draw(graphics, width, height, shown);
    }

    private static void draw(GuiGraphics graphics, int width, int height, float strength) {
        graphics.flush();
        int red = (rgb >> 16) & 0xFF, green = (rgb >> 8) & 0xFF, blue = rgb & 0xFF;
        int middle = Math.round(255 * Math.min(1.0F, strength * 0.2F));
        int edge = Math.round(255 * Math.min(1.0F, strength * 0.75F));
        float cx = width / 2.0F, cy = height / 2.0F;
        // the rays: evenly round, and through the four corners so the outer ring reaches them
        double[] angles = new double[RAYS + 4];
        for (int i = 0; i < RAYS; i++) angles[i] = Math.PI * 2.0 * i / RAYS;
        angles[RAYS] = Math.atan2(cy, cx);
        angles[RAYS + 1] = Math.PI - angles[RAYS];
        angles[RAYS + 2] = Math.PI + angles[RAYS];
        angles[RAYS + 3] = Math.PI * 2.0 - angles[RAYS];
        Arrays.sort(angles);
        int n = angles.length;
        float[] ix = new float[n], iy = new float[n], ox = new float[n], oy = new float[n];
        for (int i = 0; i < n; i++) {
            double c = Math.cos(angles[i]), s = Math.sin(angles[i]);
            ix[i] = cx + (float) (c * cx * INNER);
            iy[i] = cy + (float) (s * cy * INNER);
            double t = Math.min(Math.abs(c) < 1.0E-9 ? Double.MAX_VALUE : cx / Math.abs(c), Math.abs(s) < 1.0E-9 ? Double.MAX_VALUE : cy / Math.abs(s));
            ox[i] = cx + (float) (c * t);
            oy[i] = cy + (float) (s * t);
        }
        Matrix4f pose = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        // an ordinary blend of the colour; the frame's alpha is left as it is
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            // the middle, flat
            b.vertex(pose, cx, cy, 0).color(red, green, blue, middle).endVertex();
            b.vertex(pose, ix[j], iy[j], 0).color(red, green, blue, middle).endVertex();
            b.vertex(pose, ix[i], iy[i], 0).color(red, green, blue, middle).endVertex();
            // the ring out to the screen's edge, rising
            b.vertex(pose, ix[i], iy[i], 0).color(red, green, blue, middle).endVertex();
            b.vertex(pose, ix[j], iy[j], 0).color(red, green, blue, middle).endVertex();
            b.vertex(pose, ox[j], oy[j], 0).color(red, green, blue, edge).endVertex();
            b.vertex(pose, ix[i], iy[i], 0).color(red, green, blue, middle).endVertex();
            b.vertex(pose, ox[j], oy[j], 0).color(red, green, blue, edge).endVertex();
            b.vertex(pose, ox[i], oy[i], 0).color(red, green, blue, edge).endVertex();
        }
        BufferUploader.drawWithShader(b.end());
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
