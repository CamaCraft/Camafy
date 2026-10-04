package net.camacraft.camafy.liquid;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A liquid that burns on its own surface ("firelogged"): the flames are part of the liquid block,
 * not a fire block floating above it. A liquid mod's block implements {@link BurnableLiquidBlock}
 * and says from its state whether it is alight; anyone else (a damage mod, a ship mod sweeping its
 * hull through a pool) asks {@link #isBurning}.
 *
 * <p>Flow Fun! is the first implementation: its flammable liquids carry a {@code burning} block
 * property, draw fire-in-liquid textures while it is set, light and hurt what is inside, spread
 * through the pool and to flammable blocks beside it, and burn the pool's sources away.
 */
public final class LiquidFire {
    private LiquidFire() {}

    /** A liquid block that can be alight. */
    public interface BurnableLiquidBlock {
        /** Whether this block state is burning. */
        boolean isBurning(BlockState state);

        /**
         * A flame that is neither an entity nor a block (a burning Valkyrien Skies ship's hull) touches the liquid at
         * {@code pos}: light it (or set it off, an explosive one) as a burning entity falling into it would. True when
         * something caught. The default lights nothing.
         *
         * @since 0.1.34
         */
        default boolean ignite(ServerLevel level, BlockPos pos, BlockState state) {
            return false;
        }
    }

    /** Whether the block state is a liquid alight on its surface. False for anything that isn't a burnable liquid. */
    public static boolean isBurning(BlockState state) {
        return state.getBlock() instanceof BurnableLiquidBlock burnable && burnable.isBurning(state);
    }

    /**
     * Whether the block state is a burnable liquid that isn't alight yet (it may still refuse to catch: a liquid that
     * doesn't burn, {@link BurnableLiquidBlock#ignite}).
     *
     * @since 0.1.34
     */
    public static boolean isUnlit(BlockState state) {
        return state.getBlock() instanceof BurnableLiquidBlock burnable && !burnable.isBurning(state);
    }

    /**
     * Lights the burnable liquid at {@code pos} from a flame that is neither an entity nor a block (a burning ship).
     * True when something caught; false for anything else there, and for a liquid already alight.
     *
     * @since 0.1.34
     */
    public static boolean ignite(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof BurnableLiquidBlock burnable && !burnable.isBurning(state)
                && burnable.ignite(level, pos, state);
    }
}
