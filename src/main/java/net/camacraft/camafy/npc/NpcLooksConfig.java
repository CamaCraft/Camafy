package net.camacraft.camafy.npc;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The {@code [npcLooks]} section of {@code camafy-common.toml}, read live (a changed file applies to the next client that
 * starts seeing a shown entity). {@code -Dcamafy.npcsHiddenFromPlayerList=false} turns the player-list removal off for a
 * run whatever the file says, on a server and on a Camafy client alike. Since 0.1.66.
 */
public final class NpcLooksConfig {
    static ForgeConfigSpec.BooleanValue HIDDEN_FROM_PLAYER_LIST;

    private NpcLooksConfig() {}

    /** Defines the section on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Entities shown to clients as players (npc.NpcLooks): Camafy NPCs' player NPCs and combat bodies").push("npcLooks");
        HIDDEN_FROM_PLAYER_LIST = b.comment(
                        "A client is told about a player NPC through a player-list entry, which it needs to spawn the NPC and keeps",
                        "for its skin. Every entry a client holds counts as an online player: the NPC's name came up in chat's tab",
                        "completion (/msg, a plain word) and, in single player, Forge opened the tab list for it (with no name in",
                        "it). On: once the client has answered a ping sent after the NPC (it has made the NPC's player), and a",
                        "second later, the entry is taken out of its list again; the NPC keeps its skin, its name and everything",
                        "else sent by its UUID. A Camafy client takes it out at once. Works with Camafy on the server alone.",
                        "Off: the entry stays while the client sees the NPC (0.1.65 and earlier).")
                .define("hiddenFromPlayerList", true);
        b.pop();
    }

    /** {@code npcLooks.hiddenFromPlayerList} (default true); {@code -Dcamafy.npcsHiddenFromPlayerList=false} forces it off. */
    public static boolean hiddenFromPlayerList() {
        if ("false".equals(System.getProperty("camafy.npcsHiddenFromPlayerList"))) return false;
        return ConfigUtil.getOr(HIDDEN_FROM_PLAYER_LIST, true);
    }
}
