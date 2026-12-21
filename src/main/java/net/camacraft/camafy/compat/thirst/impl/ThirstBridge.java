package net.camacraft.camafy.compat.thirst.impl;

import net.minecraft.world.entity.player.Player;

/**
 * What Camafy needs from Thirst Was Taken. {@link ThirstImpl} implements it with the mod's own
 * classes and is only loaded when the mod is installed; {@link #NONE} answers without it.
 */
public interface ThirstBridge {
    /** Adds thirst and quenching, as the mod's own drinks do (server). */
    void drink(Player player, int thirst, int quenched);

    /** {thirst, quenched}, or null when the player has no thirst (yet). */
    int[] values(Player player);

    /** Sets thirst and quenching (server) and tells the player's client (0.1.99). */
    void set(Player player, int thirst, int quenched);

    /**
     * Whether the player's thirst runs (0.1.99): the mod's own switch ({@code shouldTickThirst}), which stops the drain
     * and the thirst damage and hides the thirst bar; kept through respawns and sent to the client.
     */
    boolean running(Player player);

    void setRunning(Player player, boolean running);

    /** Thirst Was Taken's client setting {@code DrinkBothHandNeeded}: drinking by hand needs the off hand empty too. */
    boolean bothHandsNeeded();

    /** Thirst Was Taken's own {@code canDrinkByHand} (water), for logs and diagnostics. */
    boolean waterByHand();

    /** The mod's purity for the liquid at a block ({@code WaterPurity.getBlockPurity}, 0.1.154). */
    default int blockPurity(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return -1;
    }

    /** The mod's {@code WaterPurity.isWaterFilledContainer} (0.1.154). */
    default boolean waterContainer(net.minecraft.world.item.ItemStack stack) {
        return false;
    }

    /** Adds a filled water container at the mod's next {@code RegisterThirstValueEvent} (each server start; 0.1.154). */
    default void registerWaterContainer(net.minecraft.world.item.Item item) {
    }

    /** The mod's {@code runningWaterPurificationAmount} (0.1.154). */
    default int runningWaterBonus() {
        return 1;
    }

    ThirstBridge NONE = new ThirstBridge() {
        @Override
        public void drink(Player player, int thirst, int quenched) {
        }

        @Override
        public int[] values(Player player) {
            return null;
        }

        @Override
        public void set(Player player, int thirst, int quenched) {
        }

        @Override
        public boolean running(Player player) {
            return true;
        }

        @Override
        public void setRunning(Player player, boolean running) {
        }

        @Override
        public boolean bothHandsNeeded() {
            return false;
        }

        @Override
        public boolean waterByHand() {
            return false;
        }
    };
}
