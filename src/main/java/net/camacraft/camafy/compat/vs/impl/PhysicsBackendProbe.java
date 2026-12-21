package net.camacraft.camafy.compat.vs.impl;

import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

/**
 * Which physics backend Valkyrien Skies runs: {@code KRUNCH_CLASSIC} (its default, which fires
 * no collision events), {@code KRUNCH_PHYSX} or {@code KRUNCH_JOLT}. VS's api doesn't say, so this
 * is read by reflection, and only by name, so nothing internal is linked against and a VS update
 * that moves it just makes the answer unknown:
 * <ol>
 *   <li>the running pipeline: {@code VSGameUtilsKt.getVsPipeline(server).getPhysicsBackendType()}
 *   (what VS's own debug HUD shows; it is fixed when the world loads);</li>
 *   <li>else the configured value, {@code VSCoreConfig.SERVER.getPhysics().getPhysicsBackend()},
 *   i.e. {@code physicsBackend} in {@code <world>/serverconfig/valkyrienskies/vs-core-server.toml}
 *   (VS's {@code /vs backend} command changes it too, for the next world load).</li>
 * </ol>
 * Checked against VS 2.4.11.
 */
final class PhysicsBackendProbe {
    private static final String UTILS = "org.valkyrienskies.mod.common.VSGameUtilsKt";
    private static final String PIPELINE = "org.valkyrienskies.core.internal.world.VsiPipeline";
    private static final String CORE_CONFIG = "org.valkyrienskies.core.impl.config.VSCoreConfig";

    /**
     * One member each through a method handle: {@code getMethod} on {@code VSGameUtilsKt} loads the types of all its
     * public methods, {@code ClientLevel} and {@code Minecraft} among them, and threw {@code NoClassDefFoundError} on every
     * dedicated server, which left only the configured value to read.
     */
    @Nullable
    private static MethodHandle getPipeline, getBackendType;
    private static boolean pipelineLinked, pipelineBroken;

    private PhysicsBackendProbe() {}

    @Nullable
    static String name(MinecraftServer server) {
        String running = running(server);
        return running != null ? running : configured();
    }

    @Nullable
    private static String running(MinecraftServer server) {
        if (pipelineBroken) return null;
        try {
            if (!pipelineLinked) {
                Class<?> pipelineClass = Class.forName(PIPELINE);
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                getPipeline = lookup.findStatic(Class.forName(UTILS), "getVsPipeline", MethodType.methodType(pipelineClass, MinecraftServer.class));
                Method backendType = pipelineClass.getMethod("getPhysicsBackendType");
                getBackendType = lookup.unreflect(backendType);
                pipelineLinked = true;
            }
            Object pipeline = getPipeline.invoke(server);
            return pipeline == null ? null : enumName(getBackendType.invoke(pipeline));
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            pipelineBroken = true;
            return null;
        }
    }

    @Nullable
    private static String configured() {
        try {
            Object server = Class.forName(CORE_CONFIG).getField("SERVER").get(null);
            Object physics = server.getClass().getMethod("getPhysics").invoke(server);
            return physics == null ? null : enumName(physics.getClass().getMethod("getPhysicsBackend").invoke(physics));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static String enumName(@Nullable Object value) {
        return value instanceof Enum<?> e ? e.name() : null;
    }
}
