package net.camacraft.camafy.compat.matchswitches;

import com.mojang.datafixers.util.Either;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * The answer Camafy's hook gives Waystones for a teleport of a refused player ({@link MatchSwitches#WAYSTONE}): the
 * teleport's error as a cancelled event's, made by name. Server thread.
 *
 * @since 0.1.95
 */
public final class WaystoneRefusal {
    private static boolean looked, works;
    private static Method entity;
    private static Constructor<?> cancelled;

    private WaystoneRefusal() {}

    /** Waystones' "cancelled" error for this teleport when its entity is refused, else null (the teleport goes on). */
    @Nullable
    public static Object of(Object context) {
        if (context == null) return null;
        if (!looked) {
            looked = true;
            try {
                entity = Class.forName("net.blay09.mods.waystones.api.IWaystoneTeleportContext").getMethod("getEntity");
                cancelled = Class.forName("net.blay09.mods.waystones.api.WaystoneTeleportError$CancelledByEvent").getConstructor();
                works = true;
            } catch (ReflectiveOperationException | LinkageError e) {
                works = false;
            }
        }
        if (!works) return null;
        try {
            Object who = entity.invoke(context);
            if (!(who instanceof Entity e) || !MatchSwitches.refused(e, MatchSwitches.WAYSTONE)) return null;
            return Either.right(cancelled.newInstance());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
