package net.camacraft.camafy.permission;

import net.camacraft.camafy.minigame.AdminBypass;
import net.minecraft.server.level.ServerPlayer;

/**
 * What a staff member's bypass lifts, asked in one place by every mod (0.1.161). There is one state a staff member
 * switches on: {@code /adminbypass} ({@link AdminBypass}; other mods' admin modes follow it through
 * {@code AdminBypassEvent}). A mod with a wait of its own (a cooldown between two uses, a warm-up before a teleport, a
 * time before something may be asked again) asks {@link #waits} before it makes a player wait, so the bypass lifts it:
 * <pre>{@code
 * if (cooldownLeft > 0 && !Bypasses.waits(player)) return refuse(...);
 * int warmup = Bypasses.waits(player) ? 0 : config.warmupSeconds();
 * }</pre>
 * A rank can be spared the waits without the bypass: the permission {@code camafy.bypass.waits} (operator level
 * {@value #WAITS_LEVEL}: no operator level reaches it, so only a permissions mod gives it). Prices, limits on how many
 * times something may be had at all, and the rules that keep players from farming rewards are not waits and are not
 * lifted here. Library code: it changes nothing until a mod asks.
 */
public final class Bypasses {
    /** {@code camafy.bypass.waits}: no cooldowns and warm-ups in any mod that asks {@link #waits}. */
    public static final String WAITS = "bypass.waits";
    /** Above every operator level: only a permissions mod gives the node. */
    public static final int WAITS_LEVEL = 5;

    private Bypasses() {}

    /** Whether {@code player} has the staff bypass ({@code /adminbypass}) on and still may. */
    public static boolean admin(ServerPlayer player) {
        return AdminBypass.active(player);
    }

    /** Whether cooldowns, warm-ups and other waits do not hold {@code player}: the bypass is on, or their rank has the node. */
    public static boolean waits(ServerPlayer player) {
        if (player == null) return false;
        return AdminBypass.active(player) || Permissions.has(player, "camafy", WAITS, WAITS_LEVEL);
    }

    /** Makes the node known to Forge before the server collects the permissions. Called once from the bypass's start. */
    public static void declare() {
        Permissions.entry("camafy", WAITS, WAITS_LEVEL);
    }
}
