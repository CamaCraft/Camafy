package net.camacraft.camafy.clientmods;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * The {@code [clientMods]} and {@code [darkness]} sections of {@code camafy-common.toml}, read live: mods every joining
 * client must have, mods none may have, the allow list, the refusal log, and True Darkness's settings held on every
 * client. {@code -Dcamafy.clientMods=false} turns both off for a run whatever the file says. Since 0.1.74 (the
 * refusals and the log 0.1.77).
 */
public final class ClientModsConfig {
    static ForgeConfigSpec.ConfigValue<List<? extends String>> REQUIRED;
    static ForgeConfigSpec.ConfigValue<String> REFUSED_MESSAGE;
    static ForgeConfigSpec.ConfigValue<List<? extends String>> FORBIDDEN;
    static ForgeConfigSpec.ConfigValue<String> REFUSED_FORBIDDEN_MESSAGE;
    static ForgeConfigSpec.BooleanValue ALLOWED_ONLY;
    static ForgeConfigSpec.ConfigValue<List<? extends String>> ALLOWED;
    static ForgeConfigSpec.ConfigValue<String> REFUSED_NOT_ALLOWED_MESSAGE;
    static ForgeConfigSpec.BooleanValue REFUSE_UNREADABLE;
    static ForgeConfigSpec.BooleanValue LOG_REFUSALS;
    static ForgeConfigSpec.BooleanValue NOTIFY_OPERATORS;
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
        b.comment("Mods every joining client must have, mods none may have, and what is logged (clientmods.ClientMods): a server's",
                "rules for the mods on its players' clients. Forge's login handshake tells the server what each client says it",
                "runs; a modified client can lie, so these stop mods left out or dropped openly into the pack, not a built cheat.").push("clientMods");
        REQUIRED = b.comment(
                        "Mod ids every joining client must have. Forge tells the server which mods a client runs during the login",
                        "handshake; a client missing one of these is refused with refusedMessage. The server needn't run them, so",
                        "client-only mods (True Darkness: darkness) can be made mandatory here. The integrated server's own player is",
                        "never refused. Empty: nothing is required beyond what Forge checks itself.")
                .defineListAllowEmpty("required", List.of(), o -> o instanceof String s && !s.isBlank());
        REFUSED_MESSAGE = b.comment("What a refused player sees; {mods} is the list of the mods they lack.")
                .define("refusedMessage", "This server needs these mods on your client: {mods}");
        FORBIDDEN = b.comment(
                        "Mod ids no joining client may have; * and ? are wildcards (\"*xray*\", \"freecam\"). A client that reports one",
                        "is refused with refusedForbiddenMessage and the attempt is logged.")
                .defineListAllowEmpty("forbidden", List.of(), o -> o instanceof String s && !s.isBlank());
        REFUSED_FORBIDDEN_MESSAGE = b.comment("What a player refused for a forbidden mod sees; {mods} is the list of those mods.")
                .define("refusedForbiddenMessage", "This server doesn't allow these mods: {mods}");
        ALLOWED_ONLY = b.comment(
                        "On: a joining client may run only the mods this server runs itself, the required ones and those in allowed;",
                        "anything else refuses it with refusedNotAllowedMessage and the attempt is logged, so a cheat mod nobody has",
                        "heard of is refused too. Every client-side extra players may use (minimaps, shaders, Vivecraft...) then",
                        "has to be in allowed. Off: only required and forbidden apply.")
                .define("allowedOnly", false);
        ALLOWED = b.comment(
                        "Mod ids a client may run beyond this server's own and the required ones, for allowedOnly; * and ? are",
                        "wildcards (\"xaero*\", \"oculus\", \"vivecraft\").")
                .defineListAllowEmpty("allowed", List.of(), o -> o instanceof String s && !s.isBlank());
        REFUSED_NOT_ALLOWED_MESSAGE = b.comment("What a player refused under allowedOnly sees; {mods} is the list of the mods not allowed.")
                .define("refusedNotAllowedMessage", "This server allows only its own mods; please remove: {mods}");
        REFUSE_UNREADABLE = b.comment(
                        "While any rule above is set: a client whose mod list can't be held against it is refused. That is a",
                        "connection with no mod list at all, a list of more than 1000 ids, or one holding an id no mod can have.",
                        "No Forge client sends any of these. Off: such a client joins unchecked.")
                .define("refuseUnreadable", true);
        LOG_REFUSALS = b.comment(
                        "Every refusal is appended to logs/camafy-refused-clients.log (under the server's folder): the time in UTC,",
                        "the player's name, UUID and address, why, the mods behind it, and every mod id the client reported.",
                        "/clientmods refused [count] shows the last ones since the server started; /clientmods mods <player> what an",
                        "online player's client reports.")
                .define("logRefusals", true);
        NOTIFY_OPERATORS = b.comment("Online operators get a chat line for each refusal.")
                .define("notifyOperators", true);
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

    public static List<? extends String> forbidden() {
        return ConfigUtil.getOr(FORBIDDEN, List.of());
    }

    public static String refusedForbiddenMessage() {
        return ConfigUtil.getOr(REFUSED_FORBIDDEN_MESSAGE, "This server doesn't allow these mods: {mods}");
    }

    public static boolean allowedOnly() {
        return ConfigUtil.getOr(ALLOWED_ONLY, false);
    }

    public static List<? extends String> allowed() {
        return ConfigUtil.getOr(ALLOWED, List.of());
    }

    public static String refusedNotAllowedMessage() {
        return ConfigUtil.getOr(REFUSED_NOT_ALLOWED_MESSAGE, "This server allows only its own mods; please remove: {mods}");
    }

    public static boolean refuseUnreadable() {
        return ConfigUtil.getOr(REFUSE_UNREADABLE, true);
    }

    public static boolean logRefusals() {
        return ConfigUtil.getOr(LOG_REFUSALS, true);
    }

    public static boolean notifyOperators() {
        return ConfigUtil.getOr(NOTIFY_OPERATORS, true);
    }

    public static boolean darknessRequired() {
        return ConfigUtil.getOr(DARKNESS_REQUIRED, false);
    }

    public static boolean darknessEnforceSettings() {
        // 0.1.110: the darkness_pinning patch, or the pack maker's own darkness.required
        if (!net.camacraft.camafy.patch.Patches.isOn("darkness_pinning") && !darknessRequired()) return false;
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
