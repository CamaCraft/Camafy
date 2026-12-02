package net.camacraft.camafy.client.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.client.gui.theme.DashboardTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Draws a screen's pictures (0.1.139): an image element or a button's icon from a link ({@link LinkImages}) or from a
 * texture of a resource pack, fitted to its box ({@code fit}: {@code contain}, the whole picture, centred;
 * {@code cover}, the box filled and the picture's middle shown; {@code stretch}). A link's picture that is still
 * loading, failed or is switched off on this client shows a plain frame. Nothing is allocated per frame.
 *
 * @since 0.1.139
 */
final class ScreenPictures {
    private ScreenPictures() {}

    static void draw(GuiGraphics g, JsonObject spec, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return;
        String fit = str(spec, "fit", "contain");
        String url = str(spec, "url", "");
        if (!url.isEmpty()) {
            LinkImages.Entry e = LinkImages.get(url);
            if (e == null || e.state != LinkImages.State.READY || e.texture == null) {
                frame(g, x, y, w, h, e != null && e.state == LinkImages.State.LOADING);
                return;
            }
            fitted(g, e.texture, x, y, w, h, e.width, e.height, fit);
            return;
        }
        ResourceLocation tex = ResourceLocation.tryParse(str(spec, "texture", ""));
        if (tex == null) return;
        int tw = Math.max(1, num(spec, "texture_width", 16)), th = Math.max(1, num(spec, "texture_height", 16));
        fitted(g, tex, x, y, w, h, tw, th, fit);
    }

    private static void fitted(GuiGraphics g, ResourceLocation tex, int x, int y, int w, int h, int iw, int ih, String fit) {
        RenderSystem.enableBlend();
        switch (fit) {
            case "stretch" -> g.blit(tex, x, y, w, h, 0, 0, iw, ih, iw, ih);
            case "cover" -> {
                double scale = Math.max(w / (double) iw, h / (double) ih);
                int rw = Math.max(1, (int) Math.round(w / scale)), rh = Math.max(1, (int) Math.round(h / scale));
                g.blit(tex, x, y, w, h, (iw - rw) / 2f, (ih - rh) / 2f, rw, rh, iw, ih);
            }
            default -> {
                double scale = Math.min(w / (double) iw, h / (double) ih);
                int dw = Math.max(1, (int) Math.round(iw * scale)), dh = Math.max(1, (int) Math.round(ih * scale));
                g.blit(tex, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh, 0, 0, iw, ih, iw, ih);
            }
        }
        RenderSystem.disableBlend();
    }

    /** The place of a picture not (yet) shown: a field-coloured box, its edge lit while the picture loads. */
    private static void frame(GuiGraphics g, int x, int y, int w, int h, boolean loading) {
        g.fill(x, y, x + w, y + h, loading ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.FIELD_EDGE);
        if (w > 2 && h > 2) g.fill(x + 1, y + 1, x + w - 1, y + h - 1, DashboardTheme.FIELD);
    }

    private static String str(@Nullable JsonObject o, String key, String fallback) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static int num(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
    }
}
