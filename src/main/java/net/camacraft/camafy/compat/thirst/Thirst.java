package net.camacraft.camafy.compat.thirst;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.SoftDep;
import net.camacraft.camafy.compat.thirst.impl.ThirstBridge;
import net.camacraft.camafy.weather.LocalWeather;
import net.camacraft.camafy.weather.RainDrink;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Weathers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.OptionalInt;

/**
 * Thirst Was Taken (mod id {@code thirst}, by Ghen, 1.20.1 Forge): the one bridge every CamaCraft
 * mod uses. Without the mod every call answers as if nobody were ever thirsty, so callers need no
 * checks of their own. Its classes are named only in {@code impl.ThirstImpl}, loaded only when the
 * mod is installed; the first failure (a renamed method in a later release) turns the bridge off
 * with one log line instead of crashing.
 *
 * <p>Drinking a liquid straight from the world, the way Thirst Was Taken drinks water, is
 * {@link LiquidDrinks}. Drinking the rain follows the local weather there ({@link #rainSip}).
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

    /**
     * Sets a player's thirst and quenching, each 0 to 20 (server side; nothing without the mod), and tells their client
     * (0.1.99). For putting back what a player had, as a minigame does when they leave it.
     */
    public static void set(Player player, int thirst, int quenched) {
        if (player.level().isClientSide() || !loaded()) return;
        ThirstBridge b = bridge();
        GUARD.run(() -> b.set(player, Math.max(0, Math.min(20, thirst)), Math.max(0, Math.min(20, quenched))));
    }

    /**
     * Whether the player's thirst runs (true without the mod): Thirst Was Taken's own switch, which a minigame turns
     * off so its players need not drink (0.1.99). Off stops the drain and the thirst damage and hides the thirst bar;
     * the mod keeps it through respawns and tells the client.
     */
    public static boolean running(Player player) {
        if (!loaded()) return true;
        ThirstBridge b = bridge();
        boolean[] out = {true};
        GUARD.run(() -> out[0] = b.running(player));
        return out[0];
    }

    /** Turns a player's thirst on or off (server side; nothing without the mod). See {@link #running}. */
    public static void setRunning(Player player, boolean running) {
        if (player.level().isClientSide() || !loaded()) return;
        ThirstBridge b = bridge();
        GUARD.run(() -> b.setRunning(player, running));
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

    /**
     * Thirst Was Taken's own {@code canDrinkByHand} ({@code config/thirst/common.toml}; off by default in the mod):
     * whether its water can be drunk straight from the world. Since 0.1.42 it also gates {@link LiquidDrinks}
     * ({@code handDrinkingFollowsThirst}). False without the mod.
     *
     * @since 0.1.42
     */
    public static boolean canDrinkByHand() {
        return waterByHand();
    }

    /** The same as {@link #canDrinkByHand()} (the 0.1.21 name). */
    public static boolean waterByHand() {
        if (!loaded()) return false;
        ThirstBridge b = bridge();
        return GUARD.call(b::waterByHand, false);
    }

    /** A cell with its own rain drink takes over from the rain around it from this intensity at the player's head. */
    private static final float DRINK_TAKES_OVER = 0.25F;

    /**
     * Thirst Was Taken's rain sip: its {@code PlayerThirst.tick} asks {@code level.isRainingAt(above the player)} for a
     * player looking straight up, about every half second, and adds rain water when it rains there (Camafy's mixin
     * {@code mixin.thirst.PlayerThirstRainMixin} sends that question here). Answers as {@code isRainingAt} does, which
     * already follows the local weather (a local rain cell is drinkable under a clear background), except where a
     * cell whose type has a {@link RainDrink} of its own rains over the player's head: that drink decides whether it
     * was water and does what it does instead (More Weathers' acid rain burns). The drink of the strongest such cell
     * there counts once it is at least a quarter strength; otherwise the strongest cell's (water without one).
     *
     * @since 0.1.36
     */
    public static boolean rainSip(Level level, BlockPos pos, Player player) {
        if (!level.isRainingAt(pos)) return false;
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return true;
        LocalWeather here = Weathers.at(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        LocalWeather.Sample strongest = null, drink = null;
        for (LocalWeather.Sample s : here.cells()) {
            if (s.intensity() <= 0.0F || !s.cell().profile().affectsPrecipitation()) continue;
            if (strongest == null || s.intensity() > strongest.intensity()) strongest = s;
            WeatherType type = s.cell().type();
            RainDrink d = type == null ? null : type.rainDrink();
            if (d != null && d != RainDrink.WATER && (drink == null || s.intensity() > drink.intensity())) drink = s;
        }
        LocalWeather.Sample pick = drink != null && drink.intensity() >= DRINK_TAKES_OVER ? drink : strongest;
        if (pick == null) return true; // the background's rain
        WeatherType type = pick.cell().type();
        RainDrink d = type == null ? null : type.rainDrink();
        return d == null || d.sip(sp, pick.cell(), pick.intensity());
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
