package net.camacraft.camafy.client.cursor;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.mixin.client.cursor.EditBoxEditableAccessor;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Style;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Deque;
import java.util.Locale;
import java.util.Optional;

/**
 * The mouse cursor takes the shape newer versions of the game give it (0.1.143, patch {@code cursor_shapes}): a text
 * cursor over a box that takes typing, a pointing hand over a button, a slider, a tab and a link in the chat or a book
 * (text with a click action), the arrow everywhere else. The system's own cursors (GLFW's standard shapes), as the
 * game itself uses since 1.21.9. Handed to the window only when the shape changes, never every frame; the arrow comes
 * back when the screen closes.
 *
 * <p>What lies under the mouse is worked out after each frame of a screen, in this order:
 * <ol>
 * <li>a link in the open chat or a book;</li>
 * <li>a {@link Source} registered for screens built from something else than the game's widgets;</li>
 * <li>a widget drawn over the screen after it (0.1.144): overlays such as JEI's ingredient list and bookmarks, whose
 * search box and buttons are no children of the screen;</li>
 * <li>the screen's children, down the path {@code getChildAt} takes, as a click would; a listener that draws parts of
 * its own answers for them as a {@link Hint};</li>
 * <li>where no child claims the point, a widget another mod drew on the screen's background (0.1.145: JEI 15.75 draws
 * its lists there, before the screen's own widgets);</li>
 * <li>where no child claims the point, a widget the screen drew itself under the mouse (0.1.144: kept in a field and
 * drawn by hand, as JEI's recipe screen does with its arrows), inside the clip area it was drawn in.</li>
 * </ol>
 * Widgets the game doesn't know as a button or a box count by their class's name (0.1.144: {@code ...Button},
 * {@code ...Checkbox} a hand, {@code ...TextField}, {@code ...TextBox}, {@code ...SearchBox} and the like a text cursor),
 * which covers Create's icon buttons and most mods' own widgets; CreativeCore's screens (WaterFrames) are a
 * {@link Source} of their own ({@code CreativeCoreCursor}). The widgets drawn are noted by two small mixins (the
 * game's widget drawing and a text box's), which do nothing while no screen is drawn. A widget of an overlay counts
 * where the mouse really is, even when the overlay hands it another point (0.1.145: JEI 15.75 hands its lists an
 * off-screen mouse while the mouse is over its search box, so the box was never seen under the mouse).
 *
 * <p>Screens that set their own cursor are left to it: Modern UI's screens, Resourceful Lib's cursor screens (the
 * Heracles quest book and its search box) and FancyMenu's editor, and any screen while the shape this patch wants
 * stays the arrow (it only ever changes the cursor away from the arrow and back). {@code -Dcamafy.cursorShapes=false}
 * turns it off.
 */
public final class CursorShapes {
    public static final String PATCH = "cursor_shapes";

    /** The shapes used, with GLFW's standard cursor for each (0: the window's default, the arrow). */
    public enum Shape {
        ARROW(0),
        TEXT(GLFW.GLFW_IBEAM_CURSOR),
        HAND(GLFW.GLFW_HAND_CURSOR),
        RESIZE_EW(GLFW.GLFW_HRESIZE_CURSOR);

        final int glfw;
        long handle = -1;

        Shape(int glfw) {
            this.glfw = glfw;
        }
    }

    /**
     * A screen, widget or other listener that knows the shape over parts it draws itself (tabs drawn by hand, a canvas
     * with clickable rows). Asked when the walk down the screen's children ends at it.
     */
    public interface Hint {
        /** The shape at the point (gui-scaled), or null to leave it to the usual rules. */
        @Nullable
        Shape cursorShape(double mouseX, double mouseY);
    }

    /**
     * Answers for screens built from something other than the game's widgets (another mod's own toolkit). Asked first,
     * every frame of every screen: return null at once for a screen that isn't yours.
     */
    @FunctionalInterface
    public interface Source {
        @Nullable
        Shape shapeAt(Screen screen, double mouseX, double mouseY);
    }

    /** Which rule decided the shape last (for the pack harness). */
    public enum Rule { NONE, LINK, SOURCE, OVERLAY, CHILD, DRAWN, OWN_CURSOR }

    /** The shape last handed to the window by this patch; null: not known (another mod's screen may have set one). */
    @Nullable
    private static Shape current = Shape.ARROW;
    @Nullable
    private static Screen lastScreen;
    private static int sets;
    private static Source[] sources = new Source[0];

    // what the frame drew under the mouse (0.1.144)
    private static boolean recording;
    private static boolean overlays;
    private static boolean onBackground;
    private static double frameX, frameY;
    @Nullable
    private static AbstractWidget drawnByScreen;
    @Nullable
    private static AbstractWidget drawnOver;
    @Nullable
    private static AbstractWidget drawnUnder;
    private static Rule rule = Rule.NONE;
    @Nullable
    private static Class<?> decidedBy;

    /** A screen that sets the cursor itself (0.1.147: the in-game browser, whose page sets it); this patch leaves it alone. */
    public interface OwnCursor {}

    /** Screens with a cursor of their own: Modern UI's, Resourceful Lib's cursor screens, FancyMenu's own. */
    private static final ClassValue<Boolean> OWN_CURSOR = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (type.getName().startsWith("de.keksuccino.fancymenu.")) return true;
            if (OwnCursor.class.isAssignableFrom(type)) return true;
            for (String name : new String[]{"icyllis.modernui.mc.MuiScreen", "com.teamresourceful.resourcefullib.client.screens.CursorScreen"}) {
                Class<?> c = load(name);
                if (c != null && c.isAssignableFrom(type)) return true;
            }
            return false;
        }
    };

    /** A widget or control the game doesn't know as a button or a box, by its class's name (or a superclass's). */
    private static final ClassValue<Shape> BY_NAME = new ClassValue<>() {
        @Override
        protected Shape computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                String n = c.getSimpleName().toLowerCase(Locale.ROOT);
                if (n.isEmpty()) continue; // an anonymous class: its superclass says
                if (n.contains("textfield") || n.contains("textbox") || n.contains("editbox") || n.contains("searchbox")
                        || n.contains("searchfield") || n.contains("textinput") || n.contains("textarea")) return Shape.TEXT;
                if (n.contains("button") || n.contains("checkbox")) return Shape.HAND;
            }
            return Shape.ARROW;
        }
    };

    private static boolean scissorResolved;
    @Nullable
    private static Field scissorStackField;
    @Nullable
    private static Field scissorDequeField;

    private CursorShapes() {}

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.cursorShapes"))) return;
        forge.addListener(EventPriority.HIGHEST, (ScreenEvent.Render.Pre e) -> beforeFrame(e.getScreen()));
        forge.addListener(EventPriority.HIGHEST, (ScreenEvent.Render.Post e) -> overlays = true);
        forge.addListener(EventPriority.HIGHEST, (ScreenEvent.BackgroundRendered e) -> background(e.getScreen(), true));
        forge.addListener(EventPriority.LOWEST, (ScreenEvent.BackgroundRendered e) -> background(e.getScreen(), false));
        forge.addListener(EventPriority.LOWEST, (ScreenEvent.Render.Post e) -> afterFrame(e.getScreen()));
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tick();
        });
        if (ModList.get().isLoaded("creativecore")) CreativeCoreCursor.install();
    }

    /**
     * The shape a widget or another toolkit's control takes by its class's name, or a superclass's (0.1.144): a text
     * cursor for {@code ...TextField}, {@code ...TextBox}, {@code ...EditBox}, {@code ...SearchBox},
     * {@code ...SearchField}, {@code ...TextInput}, {@code ...TextArea}; a hand for {@code ...Button} and
     * {@code ...Checkbox}; else the arrow. Worked out once per class.
     */
    public static Shape nameShape(Class<?> type) {
        return BY_NAME.get(type);
    }

    /** Adds a {@link Source}: asked first, every frame of every screen, so keep it quick (0.1.144). */
    public static synchronized void addSource(Source source) {
        if (source == null) return;
        Source[] next = Arrays.copyOf(sources, sources.length + 1);
        next[sources.length] = source;
        sources = next;
    }

    /** The shape this patch last set (for the pack harness); null when not known. */
    @Nullable
    public static Shape current() {
        return current;
    }

    /** How many times this patch handed the window a cursor (for the pack harness: once per change, never per frame). */
    public static int sets() {
        return sets;
    }

    /** Which rule decided the last frame's shape, and the class it came from (for the pack harness). */
    public static String decidedBy() {
        return rule.name().toLowerCase(Locale.ROOT) + (decidedBy == null ? "" : ":" + decidedBy.getName());
    }

    /**
     * From the widget mixins (0.1.144): {@code widget} is drawn with the mouse at ({@code mouseX}, {@code mouseY}) in
     * the coordinates it was handed. Noted when the mouse is over it and inside the area the drawing is clipped to; the
     * last one drawn is the one on top. A widget another mod draws on the screen's background or over it also counts
     * where the mouse really is (0.1.145). Nothing while no screen is drawn.
     */
    public static void drawn(AbstractWidget widget, GuiGraphics graphics, int mouseX, int mouseY) {
        if (!recording) return;
        boolean overlay = overlays || onBackground;
        if (!(widget.isMouseOver(mouseX, mouseY) || (overlay && overAtRealMouse(widget, graphics))) || !insideClip(graphics)) return;
        if (overlays) drawnOver = widget;
        else if (onBackground) drawnUnder = widget;
        else drawnByScreen = widget;
    }

    /** Another mod draws on the screen's background (0.1.145): what it draws there is its overlay, not the screen's. */
    private static void background(Screen screen, boolean starts) {
        onBackground = starts && recording && !overlays && screen == Minecraft.getInstance().screen;
    }

    /**
     * Whether the mouse, where it really is this frame, lies over {@code widget} in the coordinates the widget is drawn
     * in (0.1.145): the drawing's translation and scale undone; never under a turned drawing.
     */
    private static boolean overAtRealMouse(AbstractWidget widget, GuiGraphics graphics) {
        Matrix4f m = graphics.pose().last().pose();
        if (Math.abs(m.m01()) > 1e-4f || Math.abs(m.m10()) > 1e-4f || Math.abs(m.m00()) < 1e-4f || Math.abs(m.m11()) < 1e-4f) return false;
        return widget.isMouseOver((frameX - m.m30()) / m.m00(), (frameY - m.m31()) / m.m11());
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && lastScreen != null) {
            lastScreen = null;
            apply(Shape.ARROW); // the screen closed: the arrow back
        }
    }

    private static void beforeFrame(Screen screen) {
        Minecraft mc = Minecraft.getInstance();
        drawnByScreen = null;
        drawnOver = null;
        drawnUnder = null;
        overlays = false;
        onBackground = false;
        recording = mc.screen == screen && !OWN_CURSOR.get(screen.getClass());
        if (recording) {
            frameX = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / Math.max(1, mc.getWindow().getScreenWidth());
            frameY = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / Math.max(1, mc.getWindow().getScreenHeight());
        }
    }

    private static void afterFrame(Screen screen) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != screen) return; // a screen drawn under another (a parent behind a dialog)
            lastScreen = screen;
            if (OWN_CURSOR.get(screen.getClass())) {
                rule = Rule.OWN_CURSOR;
                decidedBy = screen.getClass();
                current = null; // it sets its own and puts the default back when its screen goes
                return;
            }
            double x = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / Math.max(1, mc.getWindow().getScreenWidth());
            double y = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / Math.max(1, mc.getWindow().getScreenHeight());
            Shape want;
            try {
                want = shapeAt(mc, screen, x, y);
            } catch (RuntimeException ex) {
                LogOnce.warn(Camafy.LOGGER, "camafy-cursor-shape", "[Camafy] the cursor's shape could not be worked out on {}; the arrow stays (logged once): {}",
                        screen.getClass().getName(), ex.toString());
                want = Shape.ARROW;
            }
            apply(want);
        } finally {
            recording = false;
            overlays = false;
            onBackground = false;
            drawnByScreen = null;
            drawnOver = null;
            drawnUnder = null;
        }
    }

    /** The shape for the point (gui-scaled coordinates) in {@code screen}. */
    public static Shape shapeAt(Minecraft mc, Screen screen, double x, double y) {
        if ((screen instanceof ChatScreen && clickable(mc.gui.getChat().getClickedComponentStyleAt(x, y)))
                || (screen instanceof BookViewScreen book && clickable(book.getClickedComponentStyleAt(x, y)))) {
            return decided(Rule.LINK, screen, Shape.HAND);
        }
        for (Source source : sources) {
            Shape s = source.shapeAt(screen, x, y);
            if (s != null) return decided(Rule.SOURCE, source, s);
        }
        AbstractWidget over = drawnOver;
        if (over != null) return decided(Rule.OVERLAY, over, shapeOf(over, x, y));
        GuiEventListener at = screen;
        for (int depth = 0; depth < 16 && at instanceof ContainerEventHandler c; depth++) {
            Optional<GuiEventListener> child = c.getChildAt(x, y);
            if (child.isEmpty() || child.get() == at) break;
            at = child.get();
        }
        Shape s = shapeOf(at, x, y);
        if (s != Shape.ARROW) return decided(Rule.CHILD, at, s);
        AbstractWidget under = drawnUnder;
        if (under != null) {
            Shape u = shapeOf(under, x, y);
            if (u != Shape.ARROW) return decided(Rule.OVERLAY, under, u);
        }
        AbstractWidget drawn = drawnByScreen;
        if (drawn != null && (at == screen || at instanceof ContainerEventHandler)) return decided(Rule.DRAWN, drawn, shapeOf(drawn, x, y));
        return decided(Rule.NONE, null, Shape.ARROW);
    }

    private static Shape decided(Rule by, @Nullable Object from, Shape shape) {
        rule = by;
        decidedBy = from == null ? null : from.getClass();
        return shape;
    }

    static Shape shapeOf(GuiEventListener widget, double x, double y) {
        if (widget instanceof Hint hint) {
            Shape s = hint.cursorShape(x, y);
            if (s != null) return s;
        }
        if (widget instanceof EditBox box) {
            return box.isVisible() && ((EditBoxEditableAccessor) box).camafy$isEditable() ? Shape.TEXT : Shape.ARROW;
        }
        if (widget instanceof MultiLineEditBox area) return area.visible ? Shape.TEXT : Shape.ARROW;
        if (widget instanceof AbstractSliderButton slider) {
            if (!slider.active || !slider.visible) return Shape.ARROW;
            return slider.isFocused() && Minecraft.getInstance().mouseHandler.isLeftPressed() ? Shape.RESIZE_EW : Shape.HAND;
        }
        if (widget instanceof AbstractButton button) return button.active && button.visible ? Shape.HAND : Shape.ARROW;
        if (widget instanceof TabButton tab) return tab.active && tab.visible && !tab.isSelected() ? Shape.HAND : Shape.ARROW;
        if (widget instanceof AbstractWidget w && w.visible) {
            Shape byName = BY_NAME.get(w.getClass());
            if (byName == Shape.TEXT) return Shape.TEXT;
            if (byName == Shape.HAND) return w.active ? Shape.HAND : Shape.ARROW;
        }
        return Shape.ARROW;
    }

    private static boolean clickable(@Nullable Style style) {
        return style != null && style.getClickEvent() != null;
    }

    /** Whether the mouse lies inside the area {@code graphics} clips its drawing to (everywhere when it clips nothing). */
    private static boolean insideClip(GuiGraphics graphics) {
        if (!scissorResolved) {
            scissorResolved = true;
            try {
                scissorStackField = ObfuscationReflectionHelper.findField(GuiGraphics.class, "f_279587_");
                scissorDequeField = ObfuscationReflectionHelper.findField(Class.forName("net.minecraft.client.gui.GuiGraphics$ScissorStack"), "f_279656_");
            } catch (ReflectiveOperationException | RuntimeException e) {
                LogOnce.warn(Camafy.LOGGER, "camafy-cursor-clip", "[Camafy] cursor shapes: the drawing's clip area can't be read; widgets drawn by hand count wherever they are (logged once): {}", e.toString());
                scissorStackField = null;
                scissorDequeField = null;
            }
        }
        if (scissorStackField == null || scissorDequeField == null) return true;
        try {
            Object stack = scissorStackField.get(graphics);
            if (stack == null) return true;
            Object top = ((Deque<?>) scissorDequeField.get(stack)).peekLast();
            if (!(top instanceof ScreenRectangle r)) return true;
            return frameX >= r.left() && frameX < r.right() && frameY >= r.top() && frameY < r.bottom();
        } catch (IllegalAccessException | RuntimeException e) {
            return true;
        }
    }

    private static void apply(Shape shape) {
        if (shape == current) return;
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        if (shape.handle == -1) {
            shape.handle = shape.glfw == 0 ? 0L : GLFW.glfwCreateStandardCursor(shape.glfw);
            if (shape.handle == -1) shape.handle = 0L;
        }
        GLFW.glfwSetCursor(window, shape.handle);
        current = shape;
        sets++;
    }

    @Nullable
    private static Class<?> load(String name) {
        try {
            return Class.forName(name, false, CursorShapes.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
