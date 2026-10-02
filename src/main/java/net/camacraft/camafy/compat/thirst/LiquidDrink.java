package net.camacraft.camafy.compat.thirst;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

/**
 * What a mouthful of a mod's liquid does when it is drunk straight from the world
 * ({@link LiquidDrinks}). The mod that owns the liquid registers one; Camafy does the rest (the
 * click, the reach and cooldown checks, Thirst Was Taken, the sound, using the block up).
 *
 * @since 0.1.21
 */
public interface LiquidDrink {
    /**
     * Whether this provider answers for the fluid at all. Asked on both sides: the client asks
     * before it sends the click, so the answer may only depend on the fluid and on settings both
     * sides share.
     */
    boolean handles(Fluid fluid);

    /**
     * Whether the liquid at {@code pos} can be drunk now (server). For example, liquids worth
     * something only from a source block. Default: always.
     */
    default boolean canDrink(ServerLevel level, BlockPos pos, FluidState state, ServerPlayer player) {
        return true;
    }

    /**
     * Drinks one mouthful (server): gives its effects and food. Returns the thirst and quenching it
     * gives (Thirst Was Taken adds them when installed) and whether it uses the block up.
     */
    Mouthful drink(ServerLevel level, BlockPos pos, FluidState state, ServerPlayer player);

    /**
     * One mouthful's worth: Thirst Was Taken's thirst (0 to 20 scale, water by hand is 3) and
     * quenching (its saturation, water by hand 2), and whether the liquid block is gone afterwards.
     */
    record Mouthful(int thirst, int quenched, boolean usesUp) {
        public static final Mouthful NOTHING = new Mouthful(0, 0, false);

        public static Mouthful of(int thirst, int quenched) {
            return new Mouthful(thirst, quenched, false);
        }

        /** The same mouthful, using the block up when {@code usesUp}. */
        public Mouthful usingUp(boolean usesUp) {
            return usesUp == this.usesUp ? this : new Mouthful(thirst, quenched, usesUp);
        }
    }
}
