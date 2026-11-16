package net.camacraft.camafy.compat.voicechat;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The {@code [voice]} section of {@code camafy-common.toml}: team voice over Simple Voice Chat ({@link TeamVoice}).
 * Every value is read live (each packet asks). Since 0.1.65.
 */
public final class VoiceConfig {
    static ForgeConfigSpec.BooleanValue TEAM_VOICE;
    static ForgeConfigSpec.DoubleValue FACTION_RANGE;
    static ForgeConfigSpec.BooleanValue BLOCK_PLAYER_GROUPS;
    static ForgeConfigSpec.BooleanValue ELIMINATED_APART;

    private VoiceConfig() {}

    /** Defines the section on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Team voice over Simple Voice Chat (only with Simple Voice Chat 2.6 on the server; nothing of it loads without)")
                .push("voice");
        TEAM_VOICE = b.comment(
                        "Team voice: a player holding Camafy's team voice key (or after /teamvoice on, for a client without Camafy)",
                        "talks to their team only (the team that counts: a running match's team over a faction over a lobby party),",
                        "and nobody else hears it, players beside them, radios and sculk included. A faction is heard within",
                        "factionRange blocks in the same dimension, a match team or party anywhere on the server. Everything else",
                        "stays Simple Voice Chat's own proximity voice. A match's eliminated players are heard only by each other",
                        "(eliminatedApart). -Dcamafy.teamVoice=false turns it off for a run. Off: Simple Voice Chat as it is.")
                .define("teamVoice", true);
        FACTION_RANGE = b.comment("How far a faction's team voice reaches without a radio, in blocks (world distance, same dimension;",
                        "a player on a Valkyrien Skies ship counts where the ship is). Simple Radio carries further.")
                .defineInRange("factionRange", 128.0, 1.0, 1_000_000.0);
        BLOCK_PLAYER_GROUPS = b.comment(
                        "Players can't make or join Simple Voice Chat groups (anyone put in one is taken out): teams are the",
                        "server's. Groups a server mod makes are untouched. -Dcamafy.voiceBlockPlayerGroups=false for a run.")
                .define("blockPlayerGroups", true);
        ELIMINATED_APART = b.comment(
                        "A running match's eliminated players (Game Start) are heard only by other eliminated players: their",
                        "proximity voice by those near them, their team voice by all of them. They still hear everyone.")
                .define("eliminatedApart", true);
        b.pop();
    }

    /** {@code voice.teamVoice} (default true), {@code -Dcamafy.teamVoice=false} wins. */
    public static boolean teamVoice() {
        if (!net.camacraft.camafy.patch.Patches.isOn("team_voice")) return false;
        if ("false".equals(System.getProperty("camafy.teamVoice"))) return false;
        return TEAM_VOICE == null || ConfigUtil.getOr(TEAM_VOICE, true);
    }

    /** {@code voice.factionRange} (default 128). */
    public static double factionRange() {
        return FACTION_RANGE == null ? 128.0 : ConfigUtil.getOr(FACTION_RANGE, 128.0);
    }

    /** {@code voice.blockPlayerGroups} (default true), {@code -Dcamafy.voiceBlockPlayerGroups=false} wins. */
    public static boolean blockPlayerGroups() {
        if ("false".equals(System.getProperty("camafy.voiceBlockPlayerGroups"))) return false;
        return BLOCK_PLAYER_GROUPS == null || ConfigUtil.getOr(BLOCK_PLAYER_GROUPS, true);
    }

    /** {@code voice.eliminatedApart} (default true). */
    public static boolean eliminatedApart() {
        return ELIMINATED_APART == null || ConfigUtil.getOr(ELIMINATED_APART, true);
    }
}
