package net.camacraft.camafy.liquid;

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
    }

    /** Whether the block state is a liquid alight on its surface. False for anything that isn't a burnable liquid. */
    public static boolean isBurning(BlockState state) {
        return state.getBlock() instanceof BurnableLiquidBlock burnable && burnable.isBurning(state);
    }
}
