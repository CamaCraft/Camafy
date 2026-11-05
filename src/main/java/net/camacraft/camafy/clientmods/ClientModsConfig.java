package net.camacraft.camafy.clientmods;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * The {@code [clientMods]} and {@code [darkness]} sections of {@code camafy-common.toml}, read live: mods every joining
 * client must have, and True Darkness's settings held on every client. {@code -Dcamafy.clientMods=false} turns both off
 * for a run whatever the file says. Since 0.1.74.
 */
public final class ClientModsConfig {
    static ForgeConfigSpec.ConfigValue<List<? extends String>> REQUIRED;
    static ForgeConfigSpec.ConfigValue<String> REFUSED_MESSAGE;
    static ForgeConfigSpec.BooleanValue DARKNESS_REQUIRED;
    static ForgeConfigSpec.BooleanValue DARKNESS_ENFORCE_SETTINGS;
    static ForgeConfigSpec.BooleanValue DARK_OVERWORLD;
    static ForgeConfigSpec.BooleanValue DARK_DEFAULT;
    static ForgeConfigSpec.BooleanValue DARK_NETHER;
    static ForgeConfigSpec.DoubleValue DARK_NETHER_FOG;
    static ForgeConfigSpec.BooleanValue DARK_END;
    static ForgeConfigSpec.DoubleValue DARK_END_FOG;
    static ForgeConfigSpec.BooleanValue DARK_SKYLESS;
    static ForgeConfigSpec.BooleanValue IGNORE_MOON_PHASE;
    static ForgeConfigSpec.BooleanValue ONLY_AFFECT_BLOCK_LIGHT;

    private ClientModsConfig() {
    }

    /** Defines both sections on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Mods every joining client must have (clientmods.ClientMods): a server's rule for client-only mods").push("clientMods");
        REQUIRED = b.comment(
                        "Mod ids every joining client must have. Forge tells the server which mods a client runs during the login",
                        "handshake; a client missing one of these is refused with refusedMessage. The server needn't run them, so",
                        "client-only mods (True Darkness: darkness) can be made mandatory here. The integrated server's own player is",
                        "never refused. Empty: nothing is required beyond what Forge checks itself.")
                .defineListAllowEmpty("required", List.of(), o -> o instanceof String s && !s.isBlank());
        REFUSED_MESSAGE = b.comment("What a refused player sees; {mods} is the list of the mods they lack.")
                .define("refusedMessage", "This server needs these mods on your client: {mods}");
        b.pop();
        b.comment("True Darkness (mod id darkness) on a server: required on every client, its settings held the same for everyone").push("darkness");
        DARKNESS_REQUIRED = b.comment(
                        "Every joining client must have True Darkness (as if 'darkness' stood in clientMods.required). Off: clients",
                        "without it may join and simply see vanilla nights.")
                .define("required", false);
        DARKNESS_ENFORCE_SETTINGS = b.comment(
                        "A joining client that has True Darkness takes the settings below for as long as it is connected: Camafy's",
                        "client sets them in the mod and sets them again whenever its config screen or file changes them, and gives",
                        "the player their own values back on disconnect. Single player is never touched. Off: every client keeps its",
                        "own darkness.properties.")
                .define("enforceSettings", true);
        DARK_OVERWORLD = b.comment("True Darkness's dark_overworld").define("darkOverworld", true);
        DARK_DEFAULT = b.comment("True Darkness's dark_default (dimensions other than the three vanilla ones)").define("darkDefault", true);
        DARK_NETHER = b.comment("True Darkness's dark_nether").define("darkNether", true);
        DARK_NETHER_FOG = b.comment("True Darkness's dark_nether_fog (0 to 1)").defineInRange("darkNetherFog", 0.5, 0.0, 1.0);
        DARK_END = b.comment("True Darkness's dark_end").define("darkEnd", true);
        DARK_END_FOG = b.comment("True Darkness's dark_end_fog (0 to 1)").defineInRange("darkEndFog", 0.0, 0.0, 1.0);
        DARK_SKYLESS = b.comment("True Darkness's dark_skyless").define("darkSkyless", true);
        IGNORE_MOON_PHASE = b.comment("True Darkness's ignore_moon_phase").define("ignoreMoonPhase", false);
        ONLY_AFFECT_BLOCK_LIGHT = b.comment("True Darkness's only_affect_block_light").define("onlyAffectBlockLight", false);
        b.pop();
    }

    /** {@code -Dcamafy.clientMods=false} stands the whole module down for a run. */
    public static boolean enabled() {
        return !"false".equals(System.getProperty("camafy.clientMods"));
    }

    public static List<? extends String> required() {
        return ConfigUtil.getOr(REQUIRED, List.of());
    }

    public static String refusedMessage() {
        return ConfigUtil.getOr(REFUSED_MESSAGE, "This server needs these mods on your client: {mods}");
    }

    public static boolean darknessRequired() {
        return ConfigUtil.getOr(DARKNESS_REQUIRED, false);
    }

    public static boolean darknessEnforceSettings() {
        return ConfigUtil.getOr(DARKNESS_ENFORCE_SETTINGS, true);
    }

    /** The settings the server holds every client to, from the file. */
    public static DarknessSync.Settings darknessSettings() {
        return new DarknessSync.Settings(
                ConfigUtil.getOr(DARK_OVERWORLD, true), ConfigUtil.getOr(DARK_DEFAULT, true),
                ConfigUtil.getOr(DARK_NETHER, true), ConfigUtil.getOr(DARK_NETHER_FOG, 0.5),
                ConfigUtil.getOr(DARK_END, true), ConfigUtil.getOr(DARK_END_FOG, 0.0),
                ConfigUtil.getOr(DARK_SKYLESS, true), ConfigUtil.getOr(IGNORE_MOON_PHASE, false),
                ConfigUtil.getOr(ONLY_AFFECT_BLOCK_LIGHT, false));
    }
}
