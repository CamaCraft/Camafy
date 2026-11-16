package net.camacraft.camafy.compat.enigmaticgraves;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code [graves]} in camafy-common.toml (0.1.107): what Enigmatic Graves' graves do beyond the mod's own rules.
 * {@code -Dcamafy.graveRules=false} stands all of it down without the file.
 */
public final class GraveConfig {
    private static ForgeConfigSpec.BooleanValue WARZONE_ROBBING;
    private static ForgeConfigSpec.DoubleValue ROBBABLE_AFTER_HOURS;
    private static ForgeConfigSpec.DoubleValue ROB_SHARE;
    private static ForgeConfigSpec.BooleanValue ROB_ONCE;
    private static ForgeConfigSpec.BooleanValue HOSTS_DECIDE;

    private GraveConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Graves (compat.enigmaticgraves): Enigmatic Graves keeps a dead player's items in a grave only they can open.",
                "Outside CamaCraft Frontiers' Warzone that stays so. -Dcamafy.graveRules=false stands everything here down.").push("graves");
        WARZONE_ROBBING = b.comment(
                        "A grave in Frontiers' Warzone that its owner hasn't opened for robbableAfterHours can be robbed by another",
                        "player (a right click): they take robShare of each stack of materials it holds (raw materials, ores, ingots,",
                        "gems, blocks, food, potions, books: anything without durability, enchantments, a custom name or items inside",
                        "it), never what was worn or held in the off hand, the Curios slots, tools, weapons, armour or containers with",
                        "contents. The item tag camafy:grave_spoils adds items that may always be taken, camafy:grave_keeps items that",
                        "never may. The owner can always open the grave and gets everything left. Off: graves are their owner's everywhere.")
                .define("warzoneRobbing", true);
        ROBBABLE_AFTER_HOURS = b.comment("Hours of real time after the death before a Warzone grave can be robbed (a restart doesn't reset it).")
                .defineInRange("robbableAfterHours", 24.0, 0.0, 24.0 * 365);
        ROB_SHARE = b.comment(
                        "The share of each stack of materials a robber takes (0.5: half; an odd item goes by chance, so a single one is",
                        "taken half the time).")
                .defineInRange("robShare", 0.5, 0.0, 1.0);
        ROB_ONCE = b.comment("A grave is robbed once: the first robber takes the share and the rest stays the owner's. Off: every robber takes",
                        "the share of what is left.")
                .define("robOnce", true);
        HOSTS_DECIDE = b.comment(
                        "A minigame host decides whether a death in its match leaves a grave (Camafy's match policies, mechanic",
                        "enigmaticgraves:grave; Game Start's rule graves): when it says no, the items drop as vanilla drops them.")
                .define("hostsDecide", true);
        b.pop();
    }

    /** The whole package (the property; then each part's own setting). */
    static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty("camafy.graveRules", ""));
    }

    static boolean warzoneRobbing() {
        if (!net.camacraft.camafy.patch.Patches.isOn("warzone_graves")) return false;
        return enabled() && (WARZONE_ROBBING == null || ConfigUtil.getOr(WARZONE_ROBBING, true));
    }

    /**
     * Milliseconds of real time after the death before a Warzone grave can be robbed. {@code -Dcamafy.graveRobDelaySeconds}
     * replaces the setting (for tests).
     */
    static long robbableAfterMillis() {
        String test = System.getProperty("camafy.graveRobDelaySeconds");
        if (test != null) {
            try {
                return Math.max(0L, (long) (Double.parseDouble(test) * 1000.0));
            } catch (NumberFormatException ignored) {
                // the setting below
            }
        }
        double hours = ROBBABLE_AFTER_HOURS == null ? 24.0 : ConfigUtil.getOr(ROBBABLE_AFTER_HOURS, 24.0);
        return (long) (hours * 3_600_000.0);
    }

    static double robShare() {
        return ROB_SHARE == null ? 0.5 : ConfigUtil.getOr(ROB_SHARE, 0.5);
    }

    static boolean robOnce() {
        return ROB_ONCE == null || ConfigUtil.getOr(ROB_ONCE, true);
    }

    static boolean hostsDecide() {
        return enabled() && (HOSTS_DECIDE == null || ConfigUtil.getOr(HOSTS_DECIDE, true));
    }

    /** Whether a fake player (a machine) may rob: never, except in tests ({@code -Dcamafy.graveTestFakeRobbers=true}). */
    static boolean fakeRobbers() {
        return Boolean.getBoolean("camafy.graveTestFakeRobbers");
    }
}
