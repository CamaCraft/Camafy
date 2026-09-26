package net.camacraft.camafy.client.gui.hud;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.GuiOverlayManager;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.client.gui.overlay.NamedGuiOverlay;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;

/**
 * Registers HUD elements as real overlays, with the checks every one of them needs and a guard
 * around the drawing.
 *
 * <p>Why a real overlay rather than a Post listener on a vanilla one: a mod that cancels a vanilla
 * overlay's Pre event (as {@link XpBarSlot} does for the XP bar while a bar is claimed) also
 * skips that overlay's Post, taking every Post-hooked element with it. Judge's popups vanished that
 * way. An overlay of its own draws regardless.
 *
 * <p>Every overlay registered here:
 * <ul>
 *   <li>is skipped while the GUI is hidden (F1) or there is no player (the default {@link Gate}s),
 *       plus any extra gates given;</li>
 *   <li>is guarded: if it throws, the error is logged once, the pose stack and shader colour are put
 *       back so the rest of the HUD draws normally, and it is tried again next frame (so a
 *       momentary failure doesn't lose it for the session).</li>
 * </ul>
 * Call these from a {@link RegisterGuiOverlaysEvent} listener on your own mod bus; the id is
 * namespaced with your mod id, as Forge does for a direct registration.
 */
public final class HudOverlays {
    private HudOverlays() {}

    /** A reason not to draw this frame. */
    @FunctionalInterface
    public interface Gate {
        /** F1 hides the HUD. Always applied. */
        Gate HIDE_GUI = mc -> mc.options.hideGui;
        /** No local player (between worlds). Always applied. */
        Gate NO_PLAYER = mc -> mc.player == null;
        /** Any screen is open (inventory, chat, pause). */
        Gate ANY_SCREEN = mc -> mc.screen != null;
        /** The death screen is showing. */
        Gate DEATH_SCREEN = mc -> mc.screen instanceof DeathScreen;
        /** The F3 debug screen is open. */
        Gate DEBUG_SCREEN = mc -> mc.options.renderDebug;
        /** The player is in spectator mode. */
        Gate SPECTATOR = mc -> mc.player != null && mc.player.isSpectator();

        boolean hides(Minecraft mc);
    }

    /** Draws just after {@code anchor}, i.e. on top of it. */
    public static void above(RegisterGuiOverlaysEvent event, VanillaGuiOverlay anchor, String id, IGuiOverlay element, Gate... gates) {
        event.registerAbove(anchor.id(), id, guarded(element, gates));
    }

    /** Draws just before {@code anchor}, i.e. underneath it. */
    public static void below(RegisterGuiOverlaysEvent event, VanillaGuiOverlay anchor, String id, IGuiOverlay element, Gate... gates) {
        event.registerBelow(anchor.id(), id, guarded(element, gates));
    }

    /** Draws after every other overlay registered so far. */
    public static void top(RegisterGuiOverlaysEvent event, String id, IGuiOverlay element, Gate... gates) {
        event.registerAboveAll(id, guarded(element, gates));
    }

    /** The same gates and guard around an overlay you register yourself (against another mod's overlay, say). */
    public static IGuiOverlay guarded(IGuiOverlay element, Gate... gates) {
        return new Guarded(element, gates.clone());
    }

    private static final class Guarded implements IGuiOverlay {
        private final IGuiOverlay element;
        private final Gate[] gates;

        Guarded(IGuiOverlay element, Gate[] gates) {
            this.element = element;
            this.gates = gates;
        }

        @Override
        public void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
            Minecraft mc = gui.getMinecraft();
            if (Gate.HIDE_GUI.hides(mc) || Gate.NO_PLAYER.hides(mc)) return;
            for (Gate gate : gates) {
                if (gate.hides(mc)) return;
            }
            Throwable failure = RenderGuard.run(graphics, () -> element.render(gui, graphics, partialTick, width, height));
            if (failure != null) {
                String name = registeredId();
                LogOnce.error(Camafy.LOGGER, "camafy:overlay/" + name,
                        "HUD overlay '{}' threw (logged once; still tried each frame)", name, failure);
            }
        }

        /** The id Forge registered this under (namespaced with the registering mod), for the log. */
        private String registeredId() {
            for (NamedGuiOverlay named : GuiOverlayManager.getOverlays()) {
                if (named.overlay() == this) return named.id().toString();
            }
            return element.getClass().getName();
        }
    }
}
