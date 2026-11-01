package net.camacraft.camafy.client.voicechat;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The {@code [voice]} section of {@code camafy-client.toml}: how this player's team voice key works. Read live. Since
 * 0.1.65.
 */
public final class VoiceClientConfig {
    private static ForgeConfigSpec.BooleanValue KEY_TOGGLES;
    private static ForgeConfigSpec.BooleanValue HUD_MARK;

    private VoiceClientConfig() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Team voice over Simple Voice Chat (only on a server running Camafy's team voice).").push("voice");
        KEY_TOGGLES = b.comment(
                        "false: hold the team voice key to talk to your team only (it opens your microphone like Simple Voice",
                        "Chat's push to talk); let go and you are back on proximity voice.",
                        "true: a press switches between your team and proximity voice; you talk as you do in Simple Voice Chat",
                        "(push to talk or voice activation).")
                .define("teamKeyToggles", false);
        HUD_MARK = b.comment("A small mark at the bottom right of the screen while you talk to your team (your team's name and colour).")
                .define("teamVoiceMark", true);
        b.pop();
    }

    /** {@code voice.teamKeyToggles} (default false: hold). */
    public static boolean keyToggles() {
        return KEY_TOGGLES != null && ConfigUtil.getOr(KEY_TOGGLES, false);
    }

    /** {@code voice.teamVoiceMark} (default true). */
    public static boolean hudMark() {
        return HUD_MARK == null || ConfigUtil.getOr(HUD_MARK, true);
    }
}
