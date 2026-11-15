package net.camacraft.camafy.economy;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code [economy]} in camafy-common.toml (0.1.96): the one switch of the economy hook, and the stand-in's settings.
 * {@code -Dcamafy.economy=false} switches the package off for a run whatever the file says.
 */
public final class EconomyConfig {
    private static ForgeConfigSpec.BooleanValue ENABLED;
    private static ForgeConfigSpec.BooleanValue STAND_IN;
    private static ForgeConfigSpec.ConfigValue<String> DIRECTORY;
    private static ForgeConfigSpec.ConfigValue<String> SINGULAR;
    private static ForgeConfigSpec.ConfigValue<String> PLURAL;
    private static ForgeConfigSpec.IntValue REFRESH_SECONDS;
    private static ForgeConfigSpec.BooleanValue ON_STORAGE;

    private EconomyConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("The economy hook (economy.Economy): the currency players earn in minigames, trade and spend, provided by an",
                "economy mod that registers itself. Mods ask Camafy for balances and changes, never the economy mod.").push("economy");
        ENABLED = b.comment("Off: no mod can read or change a balance (every call answers that there is no economy), the stand-in",
                        "stays idle and /camafy money says so. -Dcamafy.economy=false does the same without the file.")
                .define("enabled", true);
        STAND_IN = b.comment("While no economy mod has registered, Camafy's stand-in keeps balances itself: one small file per player",
                        "in the directory below. It stands down by itself as soon as an economy mod registers. Off: no economy",
                        "until one does.")
                .define("standIn", true);
        DIRECTORY = b.comment("The stand-in's folder. Empty: camafy/economy in the world's folder. An absolute path (or one relative",
                        "to the game folder) that several servers on one machine share gives them one balance per player: each",
                        "file is read fresh for every change, written whole and at once, and a change holds the folder's lock",
                        "file while it reads and writes, so two servers never lose each other's changes.")
                .define("directory", "");
        SINGULAR = b.comment("The stand-in currency's name for one.")
                .define("currencySingular", "coin");
        PLURAL = b.comment("The stand-in currency's name for several.")
                .define("currencyPlural", "coins");
        REFRESH_SECONDS = b.comment("Seconds between fresh reads of online players' balances for what is shown (placeholders, screens):",
                        "another server, or the economy mod itself, may have changed them. 0: only reads and changes refresh them.")
                .defineInRange("cacheRefreshSeconds", 60, 0, 3600);
        ON_STORAGE = b.comment("The stand-in keeps the balances on Camafy's shared storage ([storage], namespace camafy.economy): in a network",
                        "the hub keeps them and every change is made there in one step, so two servers can never spend the same coins.",
                        "The 0.1.96 files in the directory above are read into it once, and the folder renamed <name>.migrated. The",
                        "ledger stays in the directory above. Off: the files as in 0.1.96. -Dcamafy.economyStorage=false does the same.")
                .define("onSharedStorage", true);
        b.pop();
    }

    /** Whether the stand-in's balances are on the shared storage (0.1.98). */
    public static boolean onSharedStorage() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.economyStorage", ""))) return false;
        return ON_STORAGE == null || ConfigUtil.getOr(ON_STORAGE, true);
    }

    /** The package's switch. */
    public static boolean enabled() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.economy", ""))) return false;
        return ENABLED == null || ConfigUtil.getOr(ENABLED, true);
    }

    public static boolean standIn() {
        return STAND_IN == null || ConfigUtil.getOr(STAND_IN, true);
    }

    public static String directory() {
        String d = DIRECTORY == null ? "" : ConfigUtil.getOr(DIRECTORY, "");
        return d == null ? "" : d.trim();
    }

    public static String currencySingular() {
        String s = SINGULAR == null ? "coin" : ConfigUtil.getOr(SINGULAR, "coin");
        return s == null || s.isBlank() ? "coin" : s;
    }

    public static String currencyPlural() {
        String s = PLURAL == null ? "coins" : ConfigUtil.getOr(PLURAL, "coins");
        return s == null || s.isBlank() ? "coins" : s;
    }

    public static int refreshSeconds() {
        return REFRESH_SECONDS == null ? 60 : ConfigUtil.getOr(REFRESH_SECONDS, 60);
    }
}
