package net.camacraft.camafy.client.gui;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Vanilla's rule for the tab list in single player, which Forge 1.20.1 changed by mistake (0.1.66; mixin
 * {@code client.npc.ForgeGuiTabListMixin}): vanilla's {@code Gui} keeps the list shut on an integrated server while
 * at most one <em>listed</em> player is online and no objective is shown in the list slot; Forge's
 * {@code ForgeGui.renderPlayerList} counts every player-list entry instead ({@code getOnlinePlayers}), listed or not, so
 * any unlisted entry (a player NPC's, Camafy's own until 0.1.66 or another mod's) opened an empty tab list. The
 * {@code [playerList]} section of {@code camafy-client.toml}, read live; {@code -Dcamafy.tabListCountsListedPlayers=false}
 * turns it off for a run.
 */
public final class TabListRule {
    private static ForgeConfigSpec.BooleanValue COUNTS_LISTED_PLAYERS;
    /** For tests (set by reflection): false leaves Forge's rule alone, as on a client without Camafy. */
    public static volatile boolean enabled = true;

    private TabListRule() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("The tab list (the player list held open with Tab).").push("playerList");
        COUNTS_LISTED_PLAYERS = b.comment(
                        "In single player vanilla shows the tab list only when more than one listed player is online (or a",
                        "scoreboard objective is shown in it). Forge counts every player-list entry, listed or not, so an entry a",
                        "server keeps out of the list (a player NPC's) opened an empty tab list. On: vanilla's rule again.")
                .define("tabListCountsListedPlayers", true);
        b.pop();
    }

    /**
     * Whether the tab list stays shut this frame although Forge would open it: the key is held in single player, no
     * objective is in the list slot and at most one listed player is online.
     */
    public static boolean keepsShut() {
        if (!enabled || "false".equals(System.getProperty("camafy.tabListCountsListedPlayers"))) return false;
        if (COUNTS_LISTED_PLAYERS != null && !ConfigUtil.getOr(COUNTS_LISTED_PLAYERS, true)) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.options.keyPlayerList.isDown() || !mc.isLocalServer()) return false;
        if (mc.level.getScoreboard().getDisplayObjective(0) != null) return false;
        return mc.player.connection.getListedOnlinePlayers().size() <= 1;
    }
}
