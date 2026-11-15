package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Whether an Oculus (or Iris) shader pack is in use, through Iris's public API
 * ({@code net.irisshaders.iris.api.v0.IrisApi}), read reflectively: Camafy never requires Oculus,
 * and a failing lookup reads as "no pack". {@link #name()} is the pack's name ({@code Iris.getCurrentPackName},
 * since 0.1.103), empty when it can't be read. {@link #drawsShadows()} says whether the pack in use draws shadows of
 * its own (since 0.1.104): Iris's own answer to "should vanilla's entity shadows be left out", read from its pipeline.
 */
public final class ShaderPacks {
    private static final MethodHandle IN_USE = find();
    private static final MethodHandle NAME = findName();
    /** Iris.getPipelineManager(), PipelineManager.getPipelineNullable(), WorldRenderingPipeline.shouldDisableVanillaEntityShadows(). */
    private static final MethodHandle[] SHADOWS = findShadows();

    private ShaderPacks() {}

    public static boolean inUse() {
        if (IN_USE == null) return false;
        try {
            return (boolean) IN_USE.invoke();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The name of the shader pack chosen in Oculus (its folder or zip name), or "" when there is none or it can't be read. */
    public static String name() {
        if (NAME == null) return "";
        try {
            Object name = NAME.invoke();
            return name == null ? "" : name.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Whether the shader pack in use draws shadows of its own (a shadow pass, which Valkyrien Skies ships are drawn
     * into as the terrain is): the case in which Iris leaves vanilla's blob shadows under entities out. False with no
     * pack, with a pack that has no shadow pass, and when it can't be read.
     *
     * @since 0.1.104
     */
    public static boolean drawsShadows() {
        if (SHADOWS == null || !inUse()) return false;
        try {
            Object manager = SHADOWS[0].invoke();
            if (manager == null) return false;
            Object pipeline = SHADOWS[1].invoke(manager);
            return pipeline != null && (boolean) SHADOWS[2].invoke(pipeline);
        } catch (Throwable t) {
            return false;
        }
    }

    private static MethodHandle[] findShadows() {
        if (!ModPresence.anyLoaded("oculus", "iris")) return null;
        try {
            ClassLoader loader = ShaderPacks.class.getClassLoader();
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris", false, loader);
            Class<?> manager = Class.forName("net.irisshaders.iris.pipeline.PipelineManager", false, loader);
            Class<?> pipeline = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPipeline", false, loader);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            return new MethodHandle[] {
                    lookup.findStatic(iris, "getPipelineManager", MethodType.methodType(manager)),
                    lookup.findVirtual(manager, "getPipelineNullable", MethodType.methodType(pipeline)),
                    lookup.findVirtual(pipeline, "shouldDisableVanillaEntityShadows", MethodType.methodType(boolean.class)),
            };
        } catch (Throwable t) {
            Camafy.LOGGER.warn("Ship shadows: couldn't read whether Oculus/Iris's shader pack draws shadows ({}); ships keep their blob shadow under a pack", t.toString());
            return null;
        }
    }

    private static MethodHandle findName() {
        if (!ModPresence.anyLoaded("oculus", "iris")) return null;
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris", false, ShaderPacks.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(iris, "getCurrentPackName", MethodType.methodType(String.class));
        } catch (Throwable t) {
            return null;
        }
    }

    private static MethodHandle find() {
        if (!ModPresence.anyLoaded("oculus", "iris")) return null;
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi", false, ShaderPacks.class.getClassLoader());
            Object instance = api.getMethod("getInstance").invoke(null);
            MethodHandle inUse = MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class));
            return inUse.bindTo(instance);
        } catch (Throwable t) {
            Camafy.LOGGER.warn("Weather: couldn't read Oculus/Iris's shader pack state ({}); weather post effects stay on", t.toString());
            return null;
        }
    }
}
