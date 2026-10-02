package net.camacraft.camafy.liquid.logging;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

/**
 * A block that keeps a liquid in its own state at any level (not just a source, as vanilla's
 * waterlogging does): Gravity Unbound's plating. It encodes the level as it would for water, and
 * {@link FluidLogging} remembers which liquid it is, so the block holds any loggable liquid.
 *
 * <p>The block still decides itself what it accepts ({@code canPlaceLiquid}, {@code placeLiquid},
 * {@code pickupBlock}); this is how a liquid mod's own flow updates the level inside it without
 * replacing the block ({@link FluidLogging#setLiquid}).
 *
 * @since 0.1.22
 */
public interface FluidLogHost {
    /**
     * The state holding {@code fluid} (any level, or empty to drain the block), or null if this
     * state can't hold it. A non-water liquid is encoded as water of the same level; the block's
     * {@code getFluidState(state)} then answers water, which the level turns back into the
     * liquid {@link FluidLogging} has recorded.
     */
    @Nullable
    BlockState withLoggedFluid(BlockState state, FluidState fluid);
}
