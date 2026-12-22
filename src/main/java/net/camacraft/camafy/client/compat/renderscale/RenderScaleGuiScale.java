package net.camacraft.camafy.client.compat.renderscale;

import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * RenderScale 2.0.0-beta.1 multiplies the window's GUI scale by its render scale and casts the product to a whole
 * number, also when it is not scaling (factor 1). With a fractional GUI scale (Modern UI's GUI scale gives 5.3 on a
 * 3440 by 1440 screen) the screens were laid out for 5.3 and drawn for 5: every menu and the HUD shrank toward the top
 * left, and the mouse met a button below and to the right of where it was drawn. Camafy answers in its place
 * ({@code mixin.client.renderscale.RenderScaleGuiScaleMixin}, patch {@code renderscale_gui_scale}): the scale as it is
 * while RenderScale isn't scaling, and the scale times the factor, fraction kept, while it draws the world, so the
 * window's width over its GUI scale stays the width the screens were laid out for.
 */
public final class RenderScaleGuiScale {
    private static MethodHandle instance;
    private static MethodHandle factor;
    private static boolean failed;

    private RenderScaleGuiScale() {}

    /** The GUI scale RenderScale should have returned for the window's own {@code guiScale}. */
    public static double scaled(double guiScale) {
        double f = factor();
        return f == 1.0 ? guiScale : guiScale * f;
    }

    private static double factor() {
        if (failed) return 1.0;
        try {
            if (factor == null) {
                Class<?> renderScale = Class.forName("dev.zelo.renderscale.RenderScale");
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                instance = lookup.findStatic(renderScale, "getInstance", MethodType.methodType(renderScale));
                factor = lookup.findVirtual(renderScale, "getCurrentScaleFactor", MethodType.methodType(double.class));
            }
            Object rs = instance.invoke();
            return rs == null ? 1.0 : (double) factor.invoke(rs);
        } catch (Throwable t) {
            failed = true;
            LoggerFactory.getLogger("Camafy").warn("[Camafy] RenderScale's scale factor could not be read; the GUI scale is left as the window has it", t);
            return 1.0;
        }
    }
}
