package net.camacraft.camafy.client.chat;

import net.camacraft.camafy.config.ConfigUtil;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.Util;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * How the chat keeps and shows its lines on this client (0.1.143): a longer history (patch {@code chat_history}: the
 * game keeps 100 messages, this keeps {@code historyLines}) and smooth scrolling (patch {@code chat_smooth_scroll}:
 * the open chat glides to where the wheel sends it instead of jumping seven lines at a time, line by line, clipped to
 * the chat's own area). Section {@code [chat]} of {@code camafy-client.toml}, read live. Mixins
 * {@code client.chat.ChatComponentHistoryMixin} and {@code client.chat.ChatComponentSmoothScrollMixin}.
 */
public final class ChatView {
    public static final String HISTORY_PATCH = "chat_history";
    public static final String SCROLL_PATCH = "chat_smooth_scroll";
    private static ForgeConfigSpec.IntValue HISTORY_LINES;
    private static ForgeConfigSpec.BooleanValue SMOOTH_SCROLL;
    private static ForgeConfigSpec.IntValue SCROLL_MILLIS;

    /** Where the open chat is shown, in lines from the bottom; eased toward the chat's own scroll position. */
    private static double shown;
    private static long lastNanos;

    private ChatView() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("The chat on this client (patches chat_history and chat_smooth_scroll).").push("chat");
        HISTORY_LINES = b.comment("How many messages the chat keeps, to scroll back through (the game keeps 100). Each message",
                        "is kept once as received and once wrapped into lines, so 1000 costs a few megabytes at most.")
                .defineInRange("historyLines", 1000, 100, 16384);
        SMOOTH_SCROLL = b.comment("The open chat scrolls smoothly: it glides to where the mouse wheel sends it instead of jumping.")
                .define("smoothScroll", true);
        SCROLL_MILLIS = b.comment("How long a smooth scroll takes to settle, in milliseconds (most of the way in a third of that).")
                .defineInRange("smoothScrollMillis", 150, 20, 1000);
        b.pop();
    }

    /** How many messages the chat keeps: {@code historyLines} with the patch on, the game's 100 otherwise. */
    public static int historyLines() {
        if (!Patches.isOn(HISTORY_PATCH) || "false".equals(System.getProperty("camafy.chatHistory"))) return 100;
        return HISTORY_LINES == null ? 1000 : ConfigUtil.getOr(HISTORY_LINES, 1000);
    }

    /** Whether the open chat scrolls smoothly now. */
    public static boolean smoothScroll() {
        if (!Patches.isOn(SCROLL_PATCH) || "false".equals(System.getProperty("camafy.chatSmoothScroll"))) return false;
        return SMOOTH_SCROLL == null || ConfigUtil.getOr(SMOOTH_SCROLL, true);
    }

    /** The shown position this frame, eased toward {@code target} (the chat's scroll position, in lines). */
    public static double step(int target) {
        long now = Util.getNanos();
        double dt = lastNanos == 0 ? 0 : Math.min(0.25, (now - lastNanos) / 1e9);
        lastNanos = now;
        double settle = (SCROLL_MILLIS == null ? 150 : ConfigUtil.getOr(SCROLL_MILLIS, 150)) / 1000.0;
        double k = 1 - Math.exp(-dt * 3.0 / settle); // about 95% of the way in settleMillis
        shown += (target - shown) * k;
        if (Math.abs(target - shown) < 0.02) shown = target;
        return shown;
    }

    /** The shown position (for the pack harness). */
    public static double shown() {
        return shown;
    }

    /** The chat jumped without a scroll to show (opened, sent, cleared, rescaled): no glide. */
    public static void snap(int to) {
        shown = to;
    }

    /** The game moved its scroll position to keep the view still while lines came in: the shown position moves with it. */
    public static void shift(int lines) {
        shown += lines;
    }
}
