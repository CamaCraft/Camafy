package net.camacraft.camafy.liquid.logging;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The mod Fluidlogged keeps a liquid beside any block of its list and answers it from every lookup by position, while the
 * block's own state says nothing about it. {@link FluidLogging} leaves liquids in blocks to it where it is installed; this
 * is how such a liquid is emptied or changed without replacing the block.
 *
 * @since 0.1.170
 */
final class FluidloggedMod {
    static final String ID = "fluidlogged";

    /** Its own flag for {@code setFluid}: the liquid gets its tick. */
    private static final int TICKS = 128;

    /** {@code setFluid(position, liquid, flags)}, which its mixin gives {@code Level}; null without the mod. */
    @Nullable
    private static final MethodHandle SET = find();

    private FluidloggedMod() {}

    /**
     * Puts {@code fluid} in place of the liquid it keeps in the block at {@code pos} (an empty one empties the block).
     * False when it keeps none there.
     */
    static boolean change(Level level, BlockPos pos, FluidState fluid, int flags) {
        if (level.getFluidState(pos).isEmpty()) return false;
        if (SET == null) return true; // the liquid stays: better than losing the block to a caller's setBlock
        try {
            boolean ignored = (boolean) SET.invokeExact(level, pos.immutable(), fluid, fluid.isEmpty() ? flags : flags | TICKS);
        } catch (Throwable t) {
            throw new IllegalStateException("Fluidlogged could not change the liquid at " + pos, t);
        }
        return true;
    }

    @Nullable
    private static MethodHandle find() {
        if (!ModPresence.isLoaded(ID)) return null;
        try {
            Class<?> extension = Class.forName("de.leximon.fluidlogged.mixin.extensions.LevelExtension");
            return MethodHandles.publicLookup()
                    .findVirtual(extension, "setFluid", MethodType.methodType(boolean.class, BlockPos.class, FluidState.class, int.class))
                    .asType(MethodType.methodType(boolean.class, Level.class, BlockPos.class, FluidState.class, int.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            Camafy.LOGGER.warn("Liquids that Fluidlogged keeps in blocks can't be changed by Camafy: {}", e.toString());
            return null;
        }
    }
}
