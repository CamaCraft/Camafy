package net.camacraft.camafy.combat;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The {@code [combat]} section of {@code camafy-common.toml}. Every value can also be changed in game with
 * {@code /combat config <name> <value>}, which writes the file: {@link #SETTINGS} lists them for the command.
 * @since 0.1.51
 */
public final class CombatConfig {
    static ForgeConfigSpec.BooleanValue ENABLED;
    static ForgeConfigSpec.IntValue TAG_SECONDS;
    static ForgeConfigSpec.BooleanValue BODY_ON_LOGOUT;
    static ForgeConfigSpec.BooleanValue BLOCK_TELEPORT_COMMANDS;
    static ForgeConfigSpec.ConfigValue<List<? extends String>> BLOCKED_COMMANDS;
    static ForgeConfigSpec.BooleanValue BLOCK_DIMENSION_TRAVEL;
    static ForgeConfigSpec.BooleanValue ALLOW_ENDER_PEARLS;
    static ForgeConfigSpec.BooleanValue ALLOW_CHORUS_FRUIT;
    static ForgeConfigSpec.BooleanValue ALLOW_ELYTRA;
    static ForgeConfigSpec.BooleanValue FAKE_PLAYERS_TAG;
    static ForgeConfigSpec.BooleanValue SHOW_TIMER;

    /** The values {@code /combat config} reads and sets, by name. */
    static final Map<String, ForgeConfigSpec.ConfigValue<?>> SETTINGS = new LinkedHashMap<>();

    private static final List<String> DEFAULT_BLOCKED_COMMANDS = List.of(
            "home", "homes", "spawn", "tpa", "tpahere", "tpaccept", "tpyes", "back", "warp", "rtp", "wild", "waystone");

    private CombatConfig() {}

    /** Defines the section on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Combat tags (/combat): what a fight between players stops for a while").push("combat");
        ENABLED = b.comment(
                        "A player who hurts another player, or is hurt by one, is in combat for tagSeconds (arrows, potions, TNT a",
                        "player lit and pets count as their player's; mobs never tag). While in combat: no hub portals, /hub or server",
                        "transfers (CamaCraft Networking asks), no teleport commands, and logging out leaves a body behind.",
                        "Off: nobody is ever in combat.")
                .define("enabled", true);
        TAG_SECONDS = b.comment("How long a hit keeps both players in combat, in seconds (each hit starts it again).")
                .defineInRange("tagSeconds", 15, 1, 3600);
        BODY_ON_LOGOUT = b.comment(
                        "A player who logs out while in combat leaves a body (an armor stand with their head, armor and held items)",
                        "for the rest of the tag. Anyone may kill it: it drops what the player carried, and the player dies when they",
                        "log back in. If it lasts, they come back with everything. Hitting it keeps it in combat.")
                .define("bodyOnLogout", true);
        BLOCK_TELEPORT_COMMANDS = b.comment(
                        "No /tp, /teleport or /spreadplayers of a player in combat, none of the commands in blockedCommands, and no",
                        "Waystones teleports.")
                .define("blockTeleportCommands", true);
        BLOCKED_COMMANDS = b.comment(
                        "Commands a player in combat can't run (the first word, also after 'execute ... run'): other mods' teleports.")
                .defineListAllowEmpty("blockedCommands", DEFAULT_BLOCKED_COMMANDS, o -> o instanceof String s && !s.isBlank());
        BLOCK_DIMENSION_TRAVEL = b.comment("No travel to another dimension (Nether and End portals, other mods' portals) in combat.")
                .define("blockDimensionTravel", false);
        ALLOW_ENDER_PEARLS = b.comment("Ender pearls still work in combat.").define("allowEnderPearls", true);
        ALLOW_CHORUS_FRUIT = b.comment("Chorus fruit still teleports in combat.").define("allowChorusFruit", true);
        ALLOW_ELYTRA = b.comment("Elytra still fly in combat (off: a player in combat drops out of the glide).").define("allowElytra", true);
        FAKE_PLAYERS_TAG = b.comment(
                        "Hits by mods' fake players (Create's deployers and the like) put players in combat. Off: only real players.")
                .define("fakePlayersTag", false);
        SHOW_TIMER = b.comment("A player in combat sees the seconds left above the hotbar.").define("showTimer", true);
        b.pop();
        SETTINGS.put("enabled", ENABLED);
        SETTINGS.put("tagSeconds", TAG_SECONDS);
        SETTINGS.put("bodyOnLogout", BODY_ON_LOGOUT);
        SETTINGS.put("blockTeleportCommands", BLOCK_TELEPORT_COMMANDS);
        SETTINGS.put("blockedCommands", BLOCKED_COMMANDS);
        SETTINGS.put("blockDimensionTravel", BLOCK_DIMENSION_TRAVEL);
        SETTINGS.put("allowEnderPearls", ALLOW_ENDER_PEARLS);
        SETTINGS.put("allowChorusFruit", ALLOW_CHORUS_FRUIT);
        SETTINGS.put("allowElytra", ALLOW_ELYTRA);
        SETTINGS.put("fakePlayersTag", FAKE_PLAYERS_TAG);
        SETTINGS.put("showTimer", SHOW_TIMER);
    }

    public static boolean enabled() {
        if (!net.camacraft.camafy.patch.Patches.isOn("combat_logging")) return false;
        return ConfigUtil.getOr(ENABLED, true);
    }

    public static int tagSeconds() {
        return ConfigUtil.getOr(TAG_SECONDS, 15);
    }

    public static boolean bodyOnLogout() {
        return ConfigUtil.getOr(BODY_ON_LOGOUT, true);
    }

    public static boolean blockTeleportCommands() {
        return ConfigUtil.getOr(BLOCK_TELEPORT_COMMANDS, true);
    }

    public static List<String> blockedCommands() {
        List<? extends String> list = ConfigUtil.getOr(BLOCKED_COMMANDS, DEFAULT_BLOCKED_COMMANDS);
        List<String> out = new ArrayList<>(list.size());
        for (String s : list) out.add(s.trim().toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
        return out;
    }

    public static boolean blockDimensionTravel() {
        return ConfigUtil.getOr(BLOCK_DIMENSION_TRAVEL, false);
    }

    public static boolean allowEnderPearls() {
        return ConfigUtil.getOr(ALLOW_ENDER_PEARLS, true);
    }

    public static boolean allowChorusFruit() {
        return ConfigUtil.getOr(ALLOW_CHORUS_FRUIT, true);
    }

    public static boolean allowElytra() {
        return ConfigUtil.getOr(ALLOW_ELYTRA, true);
    }

    public static boolean fakePlayersTag() {
        return ConfigUtil.getOr(FAKE_PLAYERS_TAG, false);
    }

    public static boolean showTimer() {
        return ConfigUtil.getOr(SHOW_TIMER, true);
    }
}
