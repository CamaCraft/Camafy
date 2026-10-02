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

    /** Thirst Was Taken's client setting {@code DrinkBothHandNeeded}: drinking by hand needs the off hand empty too. */
    boolean bothHandsNeeded();

    /** Thirst Was Taken's own {@code canDrinkByHand} (water), for logs and diagnostics. */
    boolean waterByHand();

    ThirstBridge NONE = new ThirstBridge() {
        @Override
        public void drink(Player player, int thirst, int quenched) {
        }

        @Override
        public int[] values(Player player) {
            return null;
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
