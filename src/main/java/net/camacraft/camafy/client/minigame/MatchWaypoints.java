package net.camacraft.camafy.client.minigame;

import com.mojang.math.Axis;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.compat.xaero.XaeroWaypoints;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.minigame.ui.MatchUi;
import net.camacraft.camafy.util.color.Argb;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * A match's waypoints. With Xaero's Minimap on the client each one is a waypoint on Xaero's own third-party list for
 * Camafy ({@link XaeroWaypoints}, origin {@code camafy:match}): coloured and named, on the minimap, in the world and on
 * the World Map, never saved into the player's waypoint sets, moved with the entity it follows and taken off when the
 * server removes it or the match ends. Camafy then draws nothing of it.
 *
 * <p>Without Xaero (or when Xaero refuses one), Camafy draws it: a small mark over the place or the entity it stands
 * for, drawn on the HUD so it shows through walls, with its label over it and the distance under it. One that is out
 * of view is held at the edge of the screen with an arrow toward it.
 *
 * <p>The place on the screen comes from the frame's own camera matrices, taken while the world is drawn (so a
 * camera another mod turns or zooms is followed), and only its direction is used: the depth is never worked out,
 * because the game may have no far plane (VS Genesis). A point on a Valkyrien Skies ship is taken to where the ship
 * is. Nothing is captured while there is no waypoint.
 */
final class MatchWaypoints {
    private static final int MARGIN = 14;
    /** Camafy's list on Xaero's maps. */
    static final ResourceLocation ORIGIN = Camafy.id("match");
    /** Ticks between two looks at where a followed entity or a ship's point is now. */
    private static final int FOLLOW_TICKS = 4;

    /** The match's waypoints that Xaero shows, by id. */
    private static final Map<String, Boolean> ON_XAERO = new HashMap<>();

    private static final Matrix4f VIEW = new Matrix4f(), PROJECTION = new Matrix4f();
    private static Vec3 camera = Vec3.ZERO;
    private static boolean captured;

    private MatchWaypoints() {}

    // ----------------------------------------------------------- Xaero's maps

    /** A waypoint arrived or changed: on Xaero's list if Xaero takes it. */
    static void changed(MatchUi.Waypoint w) {
        place(Minecraft.getInstance(), w, 0.0F);
    }

    static void removed(String id) {
        if (ON_XAERO.remove(id) != null) XaeroWaypoints.remove(ORIGIN, id);
    }

    static void clearAll() {
        if (ON_XAERO.isEmpty()) return;
        ON_XAERO.clear();
        XaeroWaypoints.clear(ORIGIN);
    }

    /** Followed entities and points on ships move: Xaero's waypoints are moved with them a few times a second. */
    static void tick(Minecraft mc, int clock) {
        if (clock % FOLLOW_TICKS != 0 || !XaeroWaypoints.available()) return;
        for (MatchUiClient.Mark mark : MatchUiClient.WAYPOINTS.values()) place(mc, mark.waypoint(), 0.0F);
    }

    private static void place(Minecraft mc, MatchUi.Waypoint w, float partial) {
        if (!XaeroWaypoints.available() || mc.level == null) return;
        ResourceKey<Level> dimension = XaeroWaypoints.dimension(w.dimension());
        if (dimension == null) dimension = mc.level.dimension();
        Vec3 at = new Vec3(w.x(), w.y(), w.z());
        if (w.entityId() >= 0 && dimension.equals(mc.level.dimension())) {
            Entity entity = mc.level.getEntity(w.entityId());
            if (entity == mc.player) {
                removed(w.id());
                return;
            }
            if (entity != null) at = entity.getPosition(partial);
        }
        if (dimension.equals(mc.level.dimension())) at = Ships.toWorld(mc.level, at);
        String name = plain(w.label());
        if (name.isEmpty()) name = w.id();
        boolean taken = XaeroWaypoints.put(ORIGIN, w.id(), dimension, Mth.floor(at.x), Mth.floor(at.y), Mth.floor(at.z), name, initials(name), w.color());
        if (taken) ON_XAERO.put(w.id(), Boolean.TRUE);
        else ON_XAERO.remove(w.id());
    }

    private static String plain(String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "").trim();
    }

    private static String initials(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) return String.valueOf(Character.toUpperCase(c));
        }
        return "M";
    }

    /** Whether Xaero shows the match's waypoints (any of them). */
    static boolean byXaero() {
        return !ON_XAERO.isEmpty();
    }

    /** Where Xaero's own list has a waypoint ("x y z"), or null when it is not there. */
    @Nullable
    static String onXaero(String id) {
        return ON_XAERO.containsKey(id) ? XaeroWaypoints.where(ORIGIN, id) : null;
    }

    // ------------------------------------------------------- Camafy's drawing

    static void capture(RenderLevelStageEvent event) {
        if (!MatchUiClient.hasWaypoints() || ON_XAERO.size() >= MatchUiClient.WAYPOINTS.size()) {
            captured = false;
            return;
        }
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_ENTITIES && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        VIEW.set(event.getPoseStack().last().pose());
        PROJECTION.set(event.getProjectionMatrix());
        camera = event.getCamera().getPosition();
        captured = true;
    }

    static void render(GuiGraphics g, Font font, float partial, int width, int height) {
        if (!captured || MatchUiClient.WAYPOINTS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        String here = mc.level.dimension().location().toString();
        for (MatchUiClient.Mark mark : MatchUiClient.WAYPOINTS.values()) {
            MatchUi.Waypoint w = mark.waypoint();
            if (ON_XAERO.containsKey(w.id())) continue;   // Xaero shows it
            if (!w.dimension().isEmpty() && !w.dimension().equals(here)) continue;
            Vec3 at = new Vec3(w.x(), w.y(), w.z());
            if (w.entityId() >= 0) {
                Entity entity = mc.level.getEntity(w.entityId());
                if (entity == mc.player) continue;
                if (entity != null) at = entity.getPosition(partial).add(0.0, entity.getBbHeight() + 0.5, 0.0);
            }
            at = Ships.toWorld(mc.level, at);
            one(g, font, w, at, width, height);
        }
    }

    private static void one(GuiGraphics g, Font font, MatchUi.Waypoint w, Vec3 at, int width, int height) {
        Vector4f v = new Vector4f((float) (at.x - camera.x), (float) (at.y - camera.y), (float) (at.z - camera.z), 1.0F);
        v.mul(VIEW);
        float viewX = v.x, viewY = v.y;
        v.mul(PROJECTION);
        float halfW = width / 2.0F, halfH = height / 2.0F;
        float dx, dy;
        boolean front = v.w > 1.0E-4F;
        if (front) {
            dx = v.x / v.w * halfW;
            dy = -v.y / v.w * halfH;
        } else {
            // behind the camera: far out along the way to turn
            float length = Math.max(1.0E-4F, Mth.sqrt(viewX * viewX + viewY * viewY));
            dx = viewX / length * 1.0E5F;
            dy = length < 1.0E-3F ? 1.0E5F : -viewY / length * 1.0E5F;
        }
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) return;
        float fitX = (halfW - MARGIN) / Math.max(1.0E-4F, Math.abs(dx)), fitY = (halfH - MARGIN) / Math.max(1.0E-4F, Math.abs(dy));
        float fit = Math.min(1.0F, Math.min(fitX, fitY));
        boolean outside = !front || fit < 1.0F;
        dx *= fit;
        dy *= fit;
        int x = Math.round(halfW + dx), y = Math.round(halfH + dy);
        // a mark over the crosshair is drawn thin, so it does not hide what is aimed at
        float alpha = !outside && Math.abs(dx) < 20.0F && Math.abs(dy) < 20.0F ? 0.45F : 1.0F;
        int color = Argb.fade(0xFF000000 | w.color(), alpha), dark = Argb.fade(0xFF000000, alpha), text = Argb.fade(0xFFFFFFFF, alpha);

        ItemStack icon = MatchUiClient.icon(w.icon());
        if (!icon.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(x - 6.0F, y - 6.0F, 0.0F);
            g.pose().scale(0.75F, 0.75F, 1.0F);
            g.renderItem(icon, 0, 0);
            g.pose().popPose();
            g.fill(x - 6, y + 7, x + 6, y + 8, color);
        } else {
            g.pose().pushPose();
            g.pose().translate(x, y, 0.0F);
            g.pose().mulPose(Axis.ZP.rotationDegrees(45.0F));
            g.fill(-4, -4, 4, 4, dark);
            g.fill(-3, -3, 3, 3, color);
            g.pose().popPose();
        }
        if (outside) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0.0F);
            g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
            for (int i = 0; i < 4; i++) g.fill(9 + i, -(3 - i), 10 + i, (3 - i) + 1, color);
            g.pose().popPose();
        }
        if (!w.label().isEmpty()) {
            int labelWidth = font.width(w.label());
            int lx = Mth.clamp(x - labelWidth / 2, 2, Math.max(2, width - 2 - labelWidth));
            int ly = y - 18 < 2 ? y + 10 : y - 18;
            g.drawString(font, w.label(), lx, ly, text, true);
        }
        if (w.distance()) {
            String metres = Math.round(camera.distanceTo(at)) + "m";
            g.pose().pushPose();
            g.pose().translate(x, y - 18 < 2 && !w.label().isEmpty() ? y + 20 : y + 10, 0.0F);
            g.pose().scale(0.75F, 0.75F, 1.0F);
            g.drawString(font, metres, -font.width(metres) / 2, 0, text, true);
            g.pose().popPose();
        }
    }
}
