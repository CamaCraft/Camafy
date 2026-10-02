package net.camacraft.camafy.compat.thirst;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.SoftDep;
import net.camacraft.camafy.compat.thirst.impl.ThirstBridge;
import net.minecraft.world.entity.player.Player;

import java.util.OptionalInt;

/**
 * Thirst Was Taken (mod id {@code thirst}, by Ghen, 1.20.1 Forge): the one bridge every CamaCraft
 * mod uses. Without the mod every call answers as if nobody were ever thirsty, so callers need no
 * checks of their own. Its classes are named only in {@code impl.ThirstImpl}, loaded only when the
 * mod is installed; the first failure (a renamed method in a later release) turns the bridge off
 * with one log line instead of crashing.
 *
 * <p>Drinking a liquid straight from the world, the way Thirst Was Taken drinks water, is
 * {@link LiquidDrinks}.
 *
 * @since 0.1.21
 */
public final class Thirst {
    public static final String MOD_ID = "thirst";

    private static final SoftDep.Guard GUARD = new SoftDep.Guard("Camafy's Thirst Was Taken bridge");
    private static volatile ThirstBridge bridge;

    private Thirst() {}

    /** Whether Thirst Was Taken is installed and the bridge works. */
    public static boolean loaded() {
        return bridge() != ThirstBridge.NONE && !GUARD.tripped();
    }

    /**
     * Adds thirst and quenching to a player, as one of the mod's drinks does (server side; nothing
     * on the client, without the mod or with nothing to add). Values below zero count as zero.
     */
    public static void drink(Player player, int thirst, int quenched) {
        if (player.level().isClientSide() || (thirst <= 0 && quenched <= 0) || !loaded()) return;
        ThirstBridge b = bridge();
        GUARD.run(() -> b.drink(player, Math.max(0, thirst), Math.max(0, quenched)));
    }

    /** The player's thirst, 0 to 20 (empty without the mod). On the client: what the server last synced. */
    public static OptionalInt thirst(Player player) {
        int[] v = values(player);
        return v == null ? OptionalInt.empty() : OptionalInt.of(v[0]);
    }

    /** The player's quenching (the mod's saturation; empty without the mod). */
    public static OptionalInt quenched(Player player) {
        int[] v = values(player);
        return v == null ? OptionalInt.empty() : OptionalInt.of(v[1]);
    }

    /** Thirst Was Taken's client setting that drinking by hand needs both hands empty (false without the mod). */
    public static boolean bothHandsNeeded() {
        if (!loaded()) return false;
        ThirstBridge b = bridge();
        return GUARD.call(b::bothHandsNeeded, true);
    }

    /** Thirst Was Taken's own {@code canDrinkByHand} (water by hand; off by default in the mod). */
    public static boolean waterByHand() {
        if (!loaded()) return false;
        ThirstBridge b = bridge();
        return GUARD.call(b::waterByHand, false);
    }

    private static int[] values(Player player) {
        if (!loaded()) return null;
        ThirstBridge b = bridge();
        return GUARD.call(() -> b.values(player), null);
    }

    private static ThirstBridge bridge() {
        ThirstBridge b = bridge;
        if (b == null) {
            // ModList must exist before the answer is cached (it does from mod construction on)
            if (!ModPresence.isLoaded(MOD_ID)) {
                if (net.minecraftforge.fml.ModList.get() == null) return ThirstBridge.NONE;
                b = ThirstBridge.NONE;
            } else {
                b = SoftDep.load(MOD_ID, "net.camacraft.camafy.compat.thirst.impl.ThirstImpl", ThirstBridge.class, ThirstBridge.NONE);
            }
            bridge = b;
        }
        return b;
    }
}
