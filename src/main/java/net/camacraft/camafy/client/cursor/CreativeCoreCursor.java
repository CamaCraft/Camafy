package net.camacraft.camafy.client.cursor;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.List;

/**
 * Patch {@code cursor_shapes} (0.1.144): the cursor over CreativeCore's screens (WaterFrames' frame and projector
 * settings, CreativeCore's config screens), which are built from CreativeCore's own controls instead of the game's
 * widgets. The control under the mouse is found as CreativeCore finds the one a click goes to (the top layer, centred
 * on the screen, then each parent's scale, scroll and padding down to the first child under the mouse) and takes its
 * shape by its class's name ({@code GuiTextfield} a text cursor, {@code GuiButton}, {@code GuiButtonIcon},
 * {@code GuiCheckBox} and the state buttons a hand). By method handles made once, so a frame allocates nothing;
 * without CreativeCore it is never made, and a CreativeCore whose classes moved turns it off with one line in the log.
 */
final class CreativeCoreCursor implements CursorShapes.Source {
    private static final String GUI = "team.creative.creativecore.common.gui.";
    private static final MethodType OBJ_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType OBJ_INT = MethodType.methodType(int.class, Object.class);
    private static final MethodType OBJ_DOUBLE = MethodType.methodType(double.class, Object.class);
    private static final MethodType OBJ_BOOL = MethodType.methodType(boolean.class, Object.class);

    private final Class<?> integrated;
    private final Class<?> parentClass;
    private final MethodHandle topLayer, layerWidth, layerHeight, scaleInv, offsetX, offsetY, contentOffset, interactable;
    private final MethodHandle controls, childControl, childX, childY, childOver;
    private boolean broken;

    private CreativeCoreCursor() throws ReflectiveOperationException {
        ClassLoader loader = CreativeCoreCursor.class.getClassLoader();
        integrated = Class.forName(GUI + "integration.IGuiIntegratedParent", false, loader);
        parentClass = Class.forName(GUI + "GuiParent", false, loader);
        Class<?> layer = Class.forName(GUI + "GuiLayer", false, loader);
        Class<?> control = Class.forName(GUI + "GuiControl", false, loader);
        Class<?> child = Class.forName(GUI + "GuiChildControl", false, loader);
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        topLayer = lookup.findVirtual(integrated, "getTopLayer", MethodType.methodType(layer)).asType(OBJ_OBJ);
        layerWidth = lookup.findVirtual(layer, "getWidth", MethodType.methodType(int.class)).asType(OBJ_INT);
        layerHeight = lookup.findVirtual(layer, "getHeight", MethodType.methodType(int.class)).asType(OBJ_INT);
        scaleInv = lookup.findVirtual(parentClass, "scaleFactorInv", MethodType.methodType(double.class)).asType(OBJ_DOUBLE);
        offsetX = lookup.findVirtual(parentClass, "getOffsetX", MethodType.methodType(double.class)).asType(OBJ_DOUBLE);
        offsetY = lookup.findVirtual(parentClass, "getOffsetY", MethodType.methodType(double.class)).asType(OBJ_DOUBLE);
        contentOffset = lookup.findVirtual(control, "getContentOffset", MethodType.methodType(int.class)).asType(OBJ_INT);
        interactable = lookup.findVirtual(control, "isInteractable", MethodType.methodType(boolean.class)).asType(OBJ_BOOL);
        Field list = parentClass.getDeclaredField("controls");
        list.setAccessible(true);
        controls = MethodHandles.lookup().unreflectGetter(list).asType(MethodType.methodType(List.class, Object.class));
        childControl = lookup.findGetter(child, "control", control).asType(OBJ_OBJ);
        childX = lookup.findVirtual(child, "getX", MethodType.methodType(int.class)).asType(OBJ_INT);
        childY = lookup.findVirtual(child, "getY", MethodType.methodType(int.class)).asType(OBJ_INT);
        childOver = lookup.findVirtual(child, "isMouseOver", MethodType.methodType(boolean.class, double.class, double.class))
                .asType(MethodType.methodType(boolean.class, Object.class, double.class, double.class));
    }

    /** Registers the source when CreativeCore's classes are there. */
    static void install() {
        try {
            CursorShapes.addSource(new CreativeCoreCursor());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.info("[Camafy] cursor shapes: CreativeCore's screens keep the arrow (its GUI classes differ: {})", e.toString());
        }
    }

    @Nullable
    @Override
    public CursorShapes.Shape shapeAt(Screen screen, double mouseX, double mouseY) {
        if (broken) return null;
        Object gui = integrated.isInstance(screen) ? screen
                : screen instanceof AbstractContainerScreen<?> container && integrated.isInstance(container.getMenu()) ? container.getMenu() : null;
        if (gui == null) return null;
        try {
            Object layer = (Object) topLayer.invokeExact(gui);
            if (layer == null) return null;
            double x = mouseX - (screen.width - (int) layerWidth.invokeExact(layer)) / 2;
            double y = mouseY - (screen.height - (int) layerHeight.invokeExact(layer)) / 2;
            Object at = controlAt(layer, x, y, 0);
            return at == null ? CursorShapes.Shape.ARROW : CursorShapes.nameShape(at.getClass());
        } catch (Throwable e) {
            broken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy-cursor-creativecore", "[Camafy] cursor shapes: CreativeCore's controls couldn't be read; its screens keep the arrow (logged once): {}", e.toString());
            return null;
        }
    }

    /** The control a click at (x, y) in {@code parent}'s coordinates would go to, as CreativeCore's GuiParent finds it. */
    @Nullable
    private Object controlAt(Object parent, double x, double y, int depth) throws Throwable {
        double inv = (double) scaleInv.invokeExact(parent);
        int offset = (int) contentOffset.invokeExact(parent);
        x = x * inv - (double) offsetX.invokeExact(parent) - offset;
        y = y * inv - (double) offsetY.invokeExact(parent) - offset;
        List<?> children = (List<?>) controls.invokeExact(parent);
        for (int i = 0, n = children.size(); i < n; i++) {
            Object child = children.get(i);
            Object control = (Object) childControl.invokeExact(child);
            if (!(boolean) interactable.invokeExact(control) || !(boolean) childOver.invokeExact(child, x, y)) continue;
            if (depth < 12 && parentClass.isInstance(control)) {
                Object inner = controlAt(control, x - (int) childX.invokeExact(child), y - (int) childY.invokeExact(child), depth + 1);
                return inner != null ? inner : control;
            }
            return control;
        }
        return null;
    }
}
