package net.camacraft.camafy.protection;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code [loginProtection]} in camafy-common.toml (patch {@code login_protection}, 0.1.129): how long a player who has
 * just logged in, arrived from another server of a network or changed dimension stays out of harm's way. Read where it
 * is used, so a value changed in the file (or by a test) holds from the next protection on.
 */
public final class LoginProtectionConfig {
    static ForgeConfigSpec.BooleanValue ON_DIMENSION_CHANGE;
    static ForgeConfigSpec.IntValue IDLE_GRACE_SECONDS;
    static ForgeConfigSpec.IntValue MAX_SECONDS;
    static ForgeConfigSpec.DoubleValue MOVE_BLOCKS;
    static ForgeConfigSpec.BooleanValue SHOW_MESSAGE;
    static ForgeConfigSpec.BooleanValue SHOW_MESSAGE_WITHOUT_COMBAT_TAGS;

    private LoginProtectionConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Login protection (patch login_protection): a player who has just logged in (a server hop of a network is a",
                        "login on the next server) can't be hurt, targeted by mobs or knocked back until they are in control: until",
                        "they act on the server (attack, use an item or a block, break, place, open a container, drop an item), press",
                        "a movement, jump, sneak, attack or use key once every loading screen is gone, walk off, or stand idle for",
                        "idleGraceSeconds once their game reports the world drawn, and never longer than maxSeconds. Damage that",
                        "ignores invulnerability (/kill, the void) still lands. Not on a respawn; not for a player who logs in in",
                        "combat (combat_logging) or whose body was killed while away.")
                .push("loginProtection");
        ON_DIMENSION_CHANGE = b.comment(
                        "Also after a change of dimension (a portal, a command, a ship's travel between planets): the game's",
                        "\"Loading terrain\" screen hides the new place while mobs there can already reach the player.")
                .define("onDimensionChange", true);
        IDLE_GRACE_SECONDS = b.comment(
                        "Seconds a player may stand idle once their game says the world is drawn (no loading screen, the chunk",
                        "under them built) before the protection ends. Counted on the reports their game sends once a second",
                        "while it is in that state (as many reports and as many seconds since the first are needed), so a game",
                        "frozen by a recipe list rebuild is not counted as idle.")
                .defineInRange("idleGraceSeconds", 10, 1, 600);
        MAX_SECONDS = b.comment(
                        "The protection ends this many seconds after it began whatever the player's game reports (a game that",
                        "never reports stays protected no longer than this).")
                .defineInRange("maxSeconds", 90, 5, 3600);
        MOVE_BLOCKS = b.comment(
                        "The protection ends once the server sees the player more than this many blocks (across the ground)",
                        "from where it began, walking, swimming or flying by themselves (a vehicle they don't steer, a ship's deck",
                        "and teleports don't count). Jumping, sneaking and sprinting end it at once.")
                .defineInRange("moveBlocks", 4.0, 0.5, 64.0);
        SHOW_MESSAGE = b.comment("A protected player sees \"Protected until you move\" above the hotbar.")
                .define("showMessage", true);
        SHOW_MESSAGE_WITHOUT_COMBAT_TAGS = b.comment(
                        "Show that line too where a match host says no combat tags hold for the player (Game Start's hub, and its games",
                        "with combat_tags off): there the protection runs quietly by default, since nothing there could hurt the player.")
                .define("showMessageWithoutCombatTags", false);
        b.pop();
    }

    public static boolean onDimensionChange() {
        return ConfigUtil.getOr(ON_DIMENSION_CHANGE, true);
    }

    public static int idleGraceSeconds() {
        return ConfigUtil.getOr(IDLE_GRACE_SECONDS, 10);
    }

    public static int maxSeconds() {
        return ConfigUtil.getOr(MAX_SECONDS, 90);
    }

    public static double moveBlocks() {
        return ConfigUtil.getOr(MOVE_BLOCKS, 4.0);
    }

    public static boolean showMessage() {
        return ConfigUtil.getOr(SHOW_MESSAGE, true);
    }

    /** 0.1.143: the line also where a host rules combat tags out (false: silent there). */
    public static boolean showMessageWithoutCombatTags() {
        return ConfigUtil.getOr(SHOW_MESSAGE_WITHOUT_COMBAT_TAGS, false);
    }
}
