package net.camacraft.camafy.client.tick;

import net.camacraft.camafy.tick.TickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * The client half of 1.20.3's tick rate: the level's manager fed by {@code camafy:tick}, the timer's target
 * ({@code Minecraft.getTickTargetMillis}), the F3 line's status, and durations shown at the rate.
 *
 * @since 0.1.57
 */
public final class ClientTickRates {
    private ClientTickRates() {
    }

    /** Whether the level the client is in runs normally; true with no level. */
    public static boolean runsNormally() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null || TickRates.of(level).runsNormally();
    }

    /** The level's rate; 20 with no level. */
    public static float tickrate() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? 20.0F : TickRates.of(level).tickrate();
    }

    /**
     * 1.20.3's {@code Minecraft.getTickTargetMillis}: the timer's milliseconds a tick, the rate's when the game runs
     * normally and that is longer than the default (the client never ticks faster than 20 a second), else the default.
     */
    public static float targetMillis(@Nullable ClientLevel level, float defaultMillis) {
        if (level != null) {
            TickRateManager manager = TickRates.of(level);
            if (manager.runsNormally()) return Math.max(defaultMillis, manager.millisecondsPerTick());
        }
        return defaultMillis;
    }

    /** {@code ClientPacketListener.handleTickingState}. */
    public static void handleState(float tickRate, boolean frozen) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        TickRateManager manager = TickRates.of(level);
        manager.setTickRate(tickRate);
        manager.setFrozen(frozen);
    }

    /** {@code ClientPacketListener.handleTickingStep}. */
    public static void handleStep(int ticks) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) TickRates.of(level).setFrozenTicksToRun(ticks);
    }

    /** 1.20.3's {@code StringUtil.formatTickDuration(int, float)}: a tick count as mm:ss or hh:mm:ss at the rate. */
    public static String formatTickDuration(int ticks, float ticksPerSecond) {
        int seconds = Mth.floor((float) ticks / ticksPerSecond);
        int minutes = seconds / 60;
        seconds %= 60;
        int hours = minutes / 60;
        minutes %= 60;
        return hours > 0
                ? String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
                : String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    /** The F3 server line's status, 1.20.3's: " (frozen - stepping)", " (frozen)", " (sprinting)" or nothing. */
    public static String debugSuffix(Minecraft minecraft) {
        ClientLevel level = minecraft.level;
        if (level == null) return "";
        TickRateManager manager = TickRates.of(level);
        String suffix;
        if (manager.isSteppingForward()) {
            suffix = " (frozen - stepping)";
        } else if (manager.isFrozen()) {
            suffix = " (frozen)";
        } else {
            suffix = "";
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null && TickRates.of(server).isSprinting()) suffix = " (sprinting)";
        return suffix;
    }

    /** The F3 server line's target milliseconds a tick, 1.20.3's: "-" while sprinting. */
    public static String debugTargetMillis(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null && TickRates.of(server).isSprinting()) return "-";
        ClientLevel level = minecraft.level;
        float millis = level == null ? 50.0F : TickRates.of(level).millisecondsPerTick();
        return String.format(Locale.ROOT, "%.1f", millis);
    }
}
