package net.camacraft.camafy.compat.twilightforest;

import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Twilight Forest's rainy and snowy cloud blocks make it rain under them through a coremod ({@code META-INF/asm/cloud.js}
 * in 4.3) that passes every value {@code Level.isRainingAt} returns through {@code twilightforest.ASMHooks.cloud(boolean,
 * Level, BlockPos)}: a no becomes a yes with such a cloud within its configured distance above. A mixin that answers
 * {@code isRainingAt} at HEAD returns before those hooks (Camafy's local weather does since 0.1.59, Serene Seasons
 * always does), so Camafy hands its own answer to the same hook ({@link #rainingAt}). Found by the main pack's profile
 * (2026-10-28): with Serene Seasons in, Twilight Forest's per-entity check stopped running. By reflection, only with
 * Twilight Forest loaded; {@code -Dcamafy.twilightCloudRain=false} turns it off. To remove it: this package and its call
 * in {@code mixin.weather.LevelRainingAtMixin}.
 */
public final class TwilightClouds {
    private TwilightClouds() {
    }

    private static volatile boolean failed;

    /** Resolved the first time an answer is asked for (ModList exists by then). */
    private static final class Holder {
        static final MethodHandle CLOUD = find();
    }

    /** {@code answer} as Twilight Forest's cloud hook would have returned it from vanilla's method. */
    public static boolean rainingAt(boolean answer, Level level, BlockPos pos) {
        MethodHandle cloud = Holder.CLOUD;
        if (cloud == null || failed) return answer;
        try {
            return (boolean) cloud.invokeExact(answer, level, pos);
        } catch (Throwable t) {
            failed = true;
            LoggerFactory.getLogger("Camafy").warn("[Camafy] Twilight Forest's cloud rain hook failed; Camafy's isRainingAt answers without it now", t);
            return answer;
        }
    }

    private static MethodHandle find() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.twilightCloudRain"))) return null;
        if (!ModPresence.isLoaded("twilightforest")) return null;
        try {
            Class<?> hooks = Class.forName("twilightforest.ASMHooks", false, TwilightClouds.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(hooks, "cloud",
                    MethodType.methodType(boolean.class, boolean.class, Level.class, BlockPos.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            LoggerFactory.getLogger("Camafy").warn("[Camafy] Twilight Forest is loaded but its cloud rain hook wasn't found ({}); "
                    + "its rainy clouds don't rain where Camafy answers isRainingAt", e.toString());
            return null;
        }
    }
}
