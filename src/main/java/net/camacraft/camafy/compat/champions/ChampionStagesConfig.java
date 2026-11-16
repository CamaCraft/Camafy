package net.camacraft.camafy.compat.champions;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code [champions]} in camafy-common.toml (0.1.109): how many champions Champions makes, and how strong, at each of
 * Majrusz's Progressive Difficulty's stages (normal, expert, master). {@code -Dcamafy.championStages=false} stands it
 * down without the file.
 */
public final class ChampionStagesConfig {
    private static ForgeConfigSpec.BooleanValue FOLLOW;
    private static final ForgeConfigSpec.DoubleValue[] SHARE = new ForgeConfigSpec.DoubleValue[3];
    private static final ForgeConfigSpec.IntValue[] MAX_TIER = new ForgeConfigSpec.IntValue[3];
    private static final double[] SHARE_DEFAULT = {0.35, 0.7, 1.0};
    private static final int[] TIER_DEFAULT = {2, 4, 5};
    private static final String[] STAGE = {"normal", "expert", "master"};

    private ChampionStagesConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Champions by difficulty stage (compat.champions): with Champions and Majrusz's Progressive Difficulty both loaded,",
                "every champion Champions is about to make is kept or refused by the stage of the player nearest the mob (Majrusz's",
                "per-player stage, as Majrusz uses it for that mob). Champions' own spawnChance (each world's serverconfig",
                "champions-server.toml) is the most there can be; each stage keeps a share of it and no tier above its cap.",
                "-Dcamafy.championStages=false stands it down.").push("champions");
        FOLLOW = b.comment("Champions follows the difficulty stages. Off: Champions' own rules everywhere.").define("followDifficultyStages", true);
        for (int i = 0; i < 3; i++) {
            SHARE[i] = b.comment("The share of Champions' attempts kept near a player at the " + STAGE[i] + " stage (1.0: all of them).")
                    .defineInRange(STAGE[i] + "Share", SHARE_DEFAULT[i], 0.0, 1.0);
            MAX_TIER[i] = b.comment("The highest champion tier made near a player at the " + STAGE[i] + " stage (Champions' tiers are 1 to 5).")
                    .defineInRange(STAGE[i] + "MaxTier", TIER_DEFAULT[i], 0, 100);
        }
        b.pop();
    }

    static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty("camafy.championStages", ""));
    }

    static boolean on() {
        if (!net.camacraft.camafy.patch.Patches.isOn("champion_stages")) return false;
        return enabled() && (FOLLOW == null || ConfigUtil.getOr(FOLLOW, true));
    }

    static double share(int stage) {
        return SHARE[stage] == null ? SHARE_DEFAULT[stage] : ConfigUtil.getOr(SHARE[stage], SHARE_DEFAULT[stage]);
    }

    static int maxTier(int stage) {
        return MAX_TIER[stage] == null ? TIER_DEFAULT[stage] : ConfigUtil.getOr(MAX_TIER[stage], TIER_DEFAULT[stage]);
    }
}
