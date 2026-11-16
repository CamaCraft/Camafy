package net.camacraft.camafy.client.compat.spiffyhud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Spiffy HUD's elements keep their place in the HUD when Gnetum is not caching it (0.1.103; switch
 * {@code -Dcamafy.spiffyHudOrder=false}; only with Spiffy x Gnetum 1.x, {@code CamafyMixinPlugin}).
 *
 * <p>Spiffy HUD draws its elements right before the chat, over the vignette and the rest of the game's HUD
 * ({@code MixinForgeGui}, at the chat overlay's turn). Gnetum replaces the loop that hook sits in, so Spiffy x Gnetum
 * cancels that mixin and draws the elements from {@code RenderGuiEvent.Pre} instead: with Gnetum's cache that lands in
 * the cached picture, which Gnetum lays over the vignette, and looks right. Without the cache (Gnetum switched off in
 * its settings, or taken out of the pack while Spiffy x Gnetum stays) the event comes first in the game's own loop and
 * every element is drawn under the whole HUD: the vignette darkens them toward the corners (to about a third in a
 * dark place), and the pumpkin, spyglass, powder snow and portal overlays cover them.
 *
 * <p>While Gnetum is not caching, the draw Spiffy x Gnetum makes in {@code RenderGuiEvent.Pre} is put off
 * ({@code mixin.client.spiffyxgnetum.SpiffyXGnetumOrderMixin}) to the chat overlay's turn, where Spiffy HUD itself
 * draws; should that turn never come (another mod replaced the overlay list), it is made at the end of the HUD. With
 * Gnetum caching nothing changes. Harness {@code hud_effects}.
 */
public final class SpiffyHudOrder {
    private static final Logger LOG = LoggerFactory.getLogger("camafy/spiffyhud");
    private static final boolean ENABLED = !"false".equals(System.getProperty("camafy.spiffyHudOrder"));

    /** Spiffy x Gnetum's listener, whose draw was put off this frame; null when none is waiting. */
    private static Object waiting;
    private static boolean drawing;
    private static Method draw;
    private static boolean failed;

    /** Gnetum's {@code config} field and its {@code isEnabled()}, looked up once; absent without Gnetum. */
    private static Field gnetumConfig;
    private static Method gnetumEnabled;
    private static boolean gnetumLooked;

    /** How many draws were put off and how many made later, for the harness. */
    private static long putOff, made;

    private SpiffyHudOrder() {
    }

    public static void init(IEventBus forgeBus) {
        if (!ENABLED || !net.camacraft.camafy.patch.Patches.isOn("spiffy_hud_order")) return;
        forgeBus.addListener(EventPriority.HIGHEST, true, RenderGuiOverlayEvent.Pre.class, SpiffyHudOrder::beforeOverlay);
        forgeBus.addListener(EventPriority.HIGHEST, true, RenderGuiEvent.Post.class, SpiffyHudOrder::afterHud);
    }

    /**
     * From Spiffy x Gnetum's {@code RenderGuiEvent.Pre} handler: true when its draw is put off to the chat overlay's
     * turn (the handler then returns without drawing).
     */
    public static boolean putOff(Object listener) {
        if (!ENABLED || drawing || failed || gnetumCaching()) return false;
        waiting = listener;
        putOff++;
        return true;
    }

    private static void beforeOverlay(RenderGuiOverlayEvent.Pre event) {
        if (waiting == null || !VanillaGuiOverlay.CHAT_PANEL.id().equals(event.getOverlay().id())) return;
        draw(event.getGuiGraphics(), event.getPartialTick());
    }

    private static void afterHud(RenderGuiEvent.Post event) {
        if (waiting != null) draw(event.getGuiGraphics(), event.getPartialTick());
    }

    private static void draw(GuiGraphics graphics, float partialTick) {
        Object listener = waiting;
        waiting = null;
        drawing = true;
        try {
            if (draw == null) draw = listener.getClass().getMethod("onRenderGui", RenderGuiEvent.Pre.class);
            draw.invoke(listener, new RenderGuiEvent.Pre(Minecraft.getInstance().getWindow(), graphics, partialTick));
            made++;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true; // from here on Spiffy x Gnetum draws where it did
            LOG.warn("Spiffy HUD's elements could not be drawn at the chat's turn, left where Spiffy x Gnetum draws them: {}", e.toString());
        } finally {
            drawing = false;
        }
    }

    /** Whether Gnetum is in and drawing the HUD through its cache (it then orders the HUD itself). */
    private static boolean gnetumCaching() {
        if (!gnetumLooked) {
            gnetumLooked = true;
            try {
                Class<?> gnetum = Class.forName("me.decce.gnetum.Gnetum");
                gnetumConfig = gnetum.getField("config");
                gnetumEnabled = gnetumConfig.getType().getMethod("isEnabled");
            } catch (ReflectiveOperationException | LinkageError e) {
                gnetumConfig = null;
                gnetumEnabled = null;
            }
        }
        if (gnetumEnabled == null) return false;
        try {
            Object config = gnetumConfig.get(null);
            return config != null && (Boolean) gnetumEnabled.invoke(config);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true; // unknown: leave the order alone
        }
    }

    /** "put off/made" counts since the start, for the harness. */
    public static String snapshot() {
        return putOff + "/" + made + (failed ? " failed" : "");
    }
}
