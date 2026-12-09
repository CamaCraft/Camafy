package net.camacraft.camafy.client.text;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;

/**
 * Text boxes select the way newer versions of the game let them (0.1.146, patch {@code text_selection}): dragging the
 * mouse over the text selects it, a double click selects the word under the mouse (with the spaces after it in a
 * one-line box, as the game does from 1.21.9), and a shift-click extends the selection by the shift key held at the
 * click (from 1.20.2; the game here read the shift key of the last key pressed in the box, so a click after typing a
 * capital letter selected instead of moving the cursor).
 *
 * <p>The game's one-line box (and every box built on it: the chat's, an anvil's, a command block's, the recipe book's,
 * JEI's search box, other mods' fields) and its multi-line box take part through two small mixins. A click a box takes
 * during a press starts the drag; the drag itself is followed from Forge's drag event, because many screens never hand
 * a drag to their boxes (the chat and every container screen, an anvil's included). A box drawn over a screen that is
 * no child of it (JEI's search box, which takes its click only when the button goes up) starts the drag from where the
 * press was; its late click then keeps the selection. A sign takes no mouse at all, in any version of the game, and a
 * book already selected this way; plain chat messages are no text box and stay unselectable, as in the game.
 *
 * <p>Nothing runs per frame but a box noting it is drawn under the mouse; the rest runs on mouse buttons and drags.
 * {@code -Dcamafy.textSelection=false} turns it off.
 */
public final class TextSelection {
    public static final String PATCH = "text_selection";
    /** Two clicks on one box this close together are a double click (the game's own threshold from 1.21.9). */
    public static final long DOUBLE_CLICK_MS = 250L;

    private static final int NONE = 0, PRESS = 1, RELEASE = 2;

    private static boolean on;
    /** Whether a mouse button is being handled now, and which. */
    private static int phase = NONE;
    private static int phaseButton = -1;

    /** The box the held button's press clicked into (or the drawn box a drag started over), and how its coordinates sit. */
    @Nullable
    private static SelectableText pressed;
    private static double tx, ty, sx = 1, sy = 1;
    private static boolean dragged;
    /** The drag box took no click of this press (it takes its click on release). */
    private static boolean late;
    /** Where the press was, in the screen's coordinates. */
    private static double pressX, pressY;
    /** The box last drawn under the mouse, and how its drawing was moved and scaled. */
    @Nullable
    private static WeakReference<SelectableText> hovered;
    private static double htx, hty, hsx = 1, hsy = 1;
    /** A drawn box the press was over but did not click (JEI's search box): a drag starts it. */
    @Nullable
    private static SelectableText candidate;
    @Nullable
    private static WeakReference<SelectableText> lastClicked;
    private static long lastClickTime;

    private static int drags, doubleClicks;

    private TextSelection() {}

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.textSelection"))) return;
        on = true;
        forge.addListener(EventPriority.HIGHEST, true, (InputEvent.MouseButton.Pre e) -> buttonStarts(e.getButton(), e.getAction()));
        forge.addListener(EventPriority.LOWEST, true, (InputEvent.MouseButton.Post e) -> buttonEnds(e.getButton()));
        forge.addListener(EventPriority.HIGH, true, (ScreenEvent.MouseDragged.Pre e) -> drag(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getMouseButton()));
        forge.addListener(EventPriority.HIGHEST, false, (ScreenEvent.MouseButtonReleased.Pre e) -> {
            if (releaseOutsideLateBox(e.getButton(), e.getMouseX(), e.getMouseY())) e.setCanceled(true);
        });
        forge.addListener((ScreenEvent.Opening e) -> forget());
        forge.addListener((ScreenEvent.Closing e) -> forget());
    }

    /** Whether the patch runs (for the pack harness). */
    public static boolean enabled() {
        return on;
    }

    /** Drag steps followed and double clicks seen since the start (for the pack harness). */
    public static int drags() {
        return drags;
    }

    public static int doubleClicks() {
        return doubleClicks;
    }

    // ---- from the mixins ----

    /**
     * A box put its cursor at a click (its own coordinates). Returns true when this is the second click on the box within
     * {@link #DOUBLE_CLICK_MS}: the box then selects the word there.
     */
    public static boolean clicked(SelectableText box, double x, double y) {
        if (!on || phase == NONE || phaseButton != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        long now = Util.getMillis();
        SelectableText last = lastClicked == null ? null : lastClicked.get();
        boolean twice = last == box && now - lastClickTime < DOUBLE_CLICK_MS;
        if (last != box) lastClicked = new WeakReference<>(box);
        lastClickTime = now;
        if (phase == PRESS) {
            pressed = box;
            late = false;
            candidate = null;
            dragged = false;
            Minecraft mc = Minecraft.getInstance();
            tx = guiX(mc) - x;
            ty = guiY(mc) - y;
            sx = sy = 1;
        }
        if (twice) doubleClicks++;
        return twice;
    }

    /**
     * Whether a click the box is about to take ends a drag that already selected in it, so the click must not move the
     * cursor: JEI hands its search box the click when the button goes up, at the drag's end.
     */
    public static boolean endsDrag(SelectableText box) {
        return on && phase == RELEASE && dragged && box == pressed;
    }

    /** A box is drawn ({@code graphics} as it is drawn with): noted when the mouse is over it. */
    public static void drawn(SelectableText box, GuiGraphics graphics) {
        if (!on) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null) return;
        Matrix4f m = graphics.pose().last().pose();
        if (Math.abs(m.m01()) > 1e-4f || Math.abs(m.m10()) > 1e-4f || Math.abs(m.m00()) < 1e-4f || Math.abs(m.m11()) < 1e-4f) return;
        double bx = (guiX(mc) - m.m30()) / m.m00(), by = (guiY(mc) - m.m31()) / m.m11();
        if (!box.camafy$isOver(bx, by)) return;
        if (hovered == null || hovered.get() != box) hovered = new WeakReference<>(box);
        htx = m.m30();
        hty = m.m31();
        hsx = m.m00();
        hsy = m.m11();
    }

    // ---- mouse ----

    private static void buttonStarts(int button, int action) {
        phase = action == GLFW.GLFW_PRESS ? PRESS : action == GLFW.GLFW_RELEASE ? RELEASE : NONE;
        phaseButton = button;
        if (phase != PRESS || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        pressed = null;
        dragged = false;
        late = false;
        candidate = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null) return;
        pressX = guiX(mc);
        pressY = guiY(mc);
        SelectableText over = hovered == null ? null : hovered.get();
        if (over != null && over.camafy$takesDrag() && over.camafy$isOver((pressX - htx) / hsx, (pressY - hty) / hsy)) candidate = over;
    }

    private static void buttonEnds(int button) {
        if (phase == RELEASE && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            pressed = null;
            candidate = null;
            dragged = false;
        }
        phase = NONE;
        phaseButton = -1;
    }

    private static void drag(Screen screen, double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        SelectableText box = pressed;
        if (box == null) {
            SelectableText over = candidate;
            if (over == null) return;
            candidate = null;
            // a box of the screen that this press did not click is left alone (a button lay over it, or it is off)
            if (isChildOf(screen, over, 0)) return;
            tx = htx;
            ty = hty;
            sx = hsx;
            sy = hsy;
            over.camafy$anchorAt((pressX - tx) / sx, (pressY - ty) / sy);
            pressed = box = over;
            late = true;
        }
        if (!box.camafy$takesDrag()) {
            pressed = null;
            return;
        }
        box.camafy$dragTo((mouseX - tx) / sx, (mouseY - ty) / sy);
        if (box.camafy$hasSelection()) dragged = true;
        drags++;
    }

    /**
     * A drag that selected in a box taking its click only when the button goes up (JEI's search box) and ends outside
     * it: that release would be a click elsewhere and take the box's focus, so typing stopped until a click back. The
     * release is not delivered; the box stays focused with its selection.
     */
    private static boolean releaseOutsideLateBox(int button, double mouseX, double mouseY) {
        if (!on || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !dragged || !late) return false;
        SelectableText box = pressed;
        return box != null && !box.camafy$isOver((mouseX - tx) / sx, (mouseY - ty) / sy);
    }

    private static boolean isChildOf(GuiEventListener parent, Object box, int depth) {
        if (!(parent instanceof ContainerEventHandler c) || depth > 8) return false;
        for (GuiEventListener child : c.children()) {
            if (child == box || isChildOf(child, box, depth + 1)) return true;
        }
        return false;
    }

    private static void forget() {
        pressed = null;
        candidate = null;
        hovered = null;
        lastClicked = null;
        dragged = false;
    }

    private static double guiX(Minecraft mc) {
        return mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / Math.max(1, mc.getWindow().getScreenWidth());
    }

    private static double guiY(Minecraft mc) {
        return mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / Math.max(1, mc.getWindow().getScreenHeight());
    }
}
