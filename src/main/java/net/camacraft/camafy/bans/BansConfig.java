package net.camacraft.camafy.bans;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The {@code [bans]} section of {@code camafy-common.toml}, read live. {@code -Dcamafy.itemBans=false} turns item bans
 * off for a run whatever the file says. Since 0.1.70.
 */
public final class BansConfig {
    static ForgeConfigSpec.BooleanValue ENABLED;
    static ForgeConfigSpec.BooleanValue INVENTORY_NOTICE;

    private BansConfig() {
    }

    /** Defines the section on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Item bans (bans.ItemBans, /itemban): items an operator bans from the server").push("bans");
        ENABLED = b.comment(
                        "Operators ban items with /itemban (permission level 3; also /camafy itemban): /itemban add <item|#tag> [kinds]",
                        "[reason], add hand, add mod <modid>, add pattern <glob>, remove, list, kinds, reload, export, import, sweep. A ban's",
                        "kinds: recipe (every recipe that makes the item is removed), inventory (taken out of inventories, ender chests,",
                        "open containers and item-held containers), pickup (can't be picked up, vanishes on the ground), use (clicks with",
                        "it do nothing), place (a block item can't be placed), jei (hidden in JEI on clients with Camafy), creative (left",
                        "out of the creative tabs); all of them by default. The list is config/camafy-itembans.json in the instance (a",
                        "hand-editable file, re-read when it changes, the file to copy to another server; /itemban export and import",
                        "move copies), synced to clients on camafy:bans. Off: nothing is banned, the command answers so.")
                .define("enabled", true);
        INVENTORY_NOTICE = b.comment("A player whose banned item is taken, or whose click with one is refused, is told so above the hotbar",
                        "(once a minute at most).")
                .define("inventoryNotice", true);
        b.pop();
    }

    public static boolean enabled() {
        if ("false".equals(System.getProperty("camafy.itemBans"))) return false;
        return ConfigUtil.getOr(ENABLED, true);
    }

    public static boolean inventoryNotice() {
        return ConfigUtil.getOr(INVENTORY_NOTICE, true);
    }
}
