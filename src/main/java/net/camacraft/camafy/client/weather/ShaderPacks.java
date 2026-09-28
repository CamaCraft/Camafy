package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Whether an Oculus (or Iris) shader pack is in use, through Iris's public API
 * ({@code net.irisshaders.iris.api.v0.IrisApi}), read reflectively: Camafy never requires Oculus,
 * and a failing lookup reads as "no pack".
 */
public final class ShaderPacks {
    private static final MethodHandle IN_USE = find();

    private ShaderPacks() {}

    public static boolean inUse() {
        if (IN_USE == null) return false;
        try {
            return (boolean) IN_USE.invoke();
        } catch (Throwable t) {
            return false;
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
