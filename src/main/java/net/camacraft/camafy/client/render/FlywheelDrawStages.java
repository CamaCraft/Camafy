package net.camacraft.camafy.client.render;

import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.Map;

/**
 * Create: Propulsion draws the blur of its fast propellers after the translucent terrain: in every frame it has Flywheel
 * draw a second time, and hides from each of the two passes what doesn't belong in it. It hides only from Flywheel's
 * instancing backend; the indirect one (most graphics cards) drew everything it holds twice. See-through parts covered
 * what is behind them twice, and the second pass cost its time in every frame, propellers or not. Here the indirect
 * backend gets the same split: the first pass draws all but the late types, the second one only those, and there is no
 * second pass when nothing of them is around.
 *
 * <p>A late type is the propellers' blur, or one a renderer of Camafy's names with {@link #drawLate} because it belongs
 * after the translucent terrain as well (the see-through parts of instanced ships: water behind them was drawn too late to
 * be seen). Without Create: Propulsion there is one pass and nothing is late.
 *
 * <p>Create: Propulsion's two members are read by name. If they aren't there, both passes draw everything, as without this.
 *
 * @since 0.1.170
 */
public final class FlywheelDrawStages {
    /** Which of the frame's two passes Create: Propulsion is having drawn: 1 in the second. */
    private static final MethodHandle STAGE;
    /** The instance types of the second pass; the first is the propellers' blur. Empty: no split. */
    private static volatile Object[] late;

    static {
        MethodHandle stage = null;
        Object[] types = {};
        try {
            Class<?> control = Class.forName("com.deltasf.createpropulsion.propeller.rendering.PropellerRenderControl");
            stage = MethodHandles.privateLookupIn(control, MethodHandles.lookup()).findStaticGetter(control, "renderStage", int.class);
            Object blur = Class.forName("com.deltasf.createpropulsion.registries.PropulsionInstanceTypes").getField("PROPELLER_OIT_BLUR").get(null);
            if (blur != null) types = new Object[]{blur};
        } catch (ReflectiveOperationException | LinkageError e) {
            LoggerFactory.getLogger("Camafy").warn("Camafy: this Create: Propulsion draws its propellers in another way ({}); Flywheel may draw everything twice", e.toString());
        }
        STAGE = stage;
        late = types;
    }

    private FlywheelDrawStages() {
    }

    /** Has the instances of this type drawn in the second pass, where there is one. Naming a type twice does nothing. */
    public static synchronized void drawLate(Object instanceType) {
        Object[] now = late;
        if (now.length == 0 || isLate(instanceType)) return;
        Object[] more = Arrays.copyOf(now, now.length + 1);
        more[now.length] = instanceType;
        late = more;
    }

    /** Whether the frame's two passes are told apart here. */
    public static boolean splits() {
        return late.length != 0;
    }

    /** Whether the instances of this type are left out of the pass that is being drawn. */
    public static boolean standsAside(Object instanceType) {
        return late.length != 0 && secondPass() != isLate(instanceType);
    }

    /** Whether the pass about to be drawn is the second one and none of these groups (by instance type) belongs in it. */
    public static boolean nothingToDraw(Map<?, ?> groups) {
        Object[] types = late;
        if (types.length == 0 || !secondPass()) return false;
        for (Object type : types) if (groups.containsKey(type)) return false;
        return true;
    }

    private static boolean isLate(Object instanceType) {
        for (Object type : late) if (type == instanceType) return true;
        return false;
    }

    private static boolean secondPass() {
        try {
            return (int) STAGE.invokeExact() == 1;
        } catch (Throwable t) {
            late = new Object[0];
            return false;
        }
    }
}
