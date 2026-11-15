package net.camacraft.camafy.compat.locks;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Locks Reforged's redstone lock. A locked door, trapdoor or gate ignores buttons, levers and plates because
 * Locks answers {@code Level.hasNeighborSignal} with false for a locked block
 * ({@code melonslise.locks.common.util.LocksUtil.locked(Level, BlockPos)}). Locks does that by adding its own
 * {@code hasNeighborSignal} to {@code Level}; Camafy's ship redstone ({@code mixin.redstone.LevelShipRedstoneMixin})
 * adds one too, and Mixin keeps only the first, so Locks' was skipped ("Method overwrite conflict for m_276867_")
 * and a locked door opened with redstone. Camafy's override asks this first instead.
 *
 * <p>Locks is reached by name (no compile dependency); the lookup is made once, on the first question. Without
 * Locks, or with {@code -Dcamafy.locksRedstone=false}, nothing is ever locked here.
 */
public final class LocksRedstone {
    private static final boolean ENABLED = !"false".equals(System.getProperty("camafy.locksRedstone"));
    private static volatile boolean resolved;
    private static MethodHandle locked;

    private LocksRedstone() {}

    /** True when Locks Reforged holds a lock on the block at {@code pos}, so redstone must not reach it. */
    public static boolean locked(Level level, BlockPos pos) {
        if (!ENABLED) return false;
        MethodHandle handle = handle();
        if (handle == null) return false;
        try {
            return (boolean) handle.invokeExact(level, pos);
        } catch (Throwable e) {
            // a Locks build whose method throws: stop asking rather than break every redstone question
            locked = null;
            Camafy.LOGGER.warn("Locks Reforged's lock check failed; locked blocks hear redstone again: {}", e.toString());
            return false;
        }
    }

    private static MethodHandle handle() {
        if (resolved) return locked;
        synchronized (LocksRedstone.class) {
            if (resolved) return locked;
            MethodHandle found = null;
            try {
                ModList mods = ModList.get();
                if (mods != null && mods.isLoaded("locks")) {
                    Class<?> util = Class.forName("melonslise.locks.common.util.LocksUtil", true, LocksRedstone.class.getClassLoader());
                    found = MethodHandles.publicLookup().findStatic(util, "locked",
                            MethodType.methodType(boolean.class, Level.class, BlockPos.class));
                }
            } catch (Throwable e) {
                Camafy.LOGGER.warn("Locks Reforged is loaded but its lock check wasn't found; locked blocks hear redstone: {}", e.toString());
                found = null;
            }
            locked = found;
            resolved = true;
            return found;
        }
    }
}
