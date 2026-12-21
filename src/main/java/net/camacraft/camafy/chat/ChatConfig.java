package net.camacraft.camafy.chat;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The {@code [chat]} section of {@code camafy-common.toml}, read live (a changed file applies to the next message).
 * {@code -Dcamafy.localChat=false} turns local chat off for a run whatever the file says. Since 0.1.65.
 */
public final class ChatConfig {
    static ForgeConfigSpec.BooleanValue LOCAL_CHAT;
    static ForgeConfigSpec.IntValue TALK_RANGE;
    static ForgeConfigSpec.IntValue SHOUT_RANGE;
    static ForgeConfigSpec.IntValue SHOUT_COOLDOWN_SECONDS;
    static ForgeConfigSpec.ConfigValue<String> SHOUT_PREFIX;
    static ForgeConfigSpec.ConfigValue<String> FACTION_PREFIX;
    static ForgeConfigSpec.ConfigValue<String> TEAM_PREFIX;
    static ForgeConfigSpec.ConfigValue<String> TALK_PREFIX;
    static ForgeConfigSpec.BooleanValue CHANNEL_TAGS;
    static ForgeConfigSpec.BooleanValue ADVANCEMENTS_NEARBY;
    static ForgeConfigSpec.BooleanValue EMOTES_NEARBY;
    static ForgeConfigSpec.BooleanValue TELL_WHEN_NOBODY_HEARS;
    static ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> SHORTCUTS;

    private ChatConfig() {}

    /** Defines the section on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Local text chat (chat.LocalChat): players' chat reaches only who is near, or their faction or team").push("chat");
        LOCAL_CHAT = b.comment(
                        "Players' chat messages go to a channel instead of the whole server: talk (players within talkRange",
                        "blocks in the same world), shout (shoutRange, once every shoutCooldownSeconds), faction (the sender's",
                        "faction, anywhere), team (the sender's team in a running match, else their lobby party). A running",
                        "match's eliminated players and spectators chat only among themselves. /ch <channel> picks a player's",
                        "channel, a prefix sends one message elsewhere. Messages stay signed player chat (chat reporting and",
                        "Chat Heads work). /msg, /tell, /teammsg and /say stay as vanilla has them; deaths, joins and leaves stay",
                        "server-wide. Works with Camafy on the server alone (vanilla clients chat as usual). On by default: the",
                        "CamaCraft server wants trade to need travel. Off: chat reaches everyone, as in vanilla.")
                .define("localChat", true);
        TALK_RANGE = b.comment("How far talk reaches, in blocks (measured in the world: a player on a Valkyrien Skies ship",
                        "counts where the ship is).")
                .defineInRange("talkRange", 64, 1, 30_000_000);
        SHOUT_RANGE = b.comment("How far a shout reaches, in blocks.").defineInRange("shoutRange", 192, 1, 30_000_000);
        SHOUT_COOLDOWN_SECONDS = b.comment("Seconds a player waits between shouts (0: no wait).")
                .defineInRange("shoutCooldownSeconds", 15, 0, 3600);
        SHOUT_PREFIX = b.comment("A message starting with this is shouted (only that message). Empty: no prefix.")
                .define("shoutPrefix", "!");
        FACTION_PREFIX = b.comment("A message starting with this goes to the sender's faction. Empty: no prefix.")
                .define("factionPrefix", "#");
        TEAM_PREFIX = b.comment("A message starting with this goes to the sender's match team or party. Empty: no prefix.")
                .define("teamPrefix", "@");
        TALK_PREFIX = b.comment("A message starting with this is talked nearby, whatever channel the sender picked. Empty: no prefix.",
                        "A prefix counts only with something after it that isn't the same character (\"...\" and \"!!!\" are plain).")
                .define("talkPrefix", ".");
        CHANNEL_TAGS = b.comment("Each routed message carries a short coloured tag naming its channel ([Talk], [Shout], [Faction] ...).")
                .define("channelTags", true);
        ADVANCEMENTS_NEARBY = b.comment("With local chat on, an advancement's chat line goes only to players within talkRange of",
                        "the player who made it (and to them). Off: to everyone, as in vanilla.")
                .define("advancementsNearby", true);
        EMOTES_NEARBY = b.comment("With local chat on, a player's /me reaches only players within talkRange. Off: everyone.")
                .define("emotesNearby", true);
        TELL_WHEN_NOBODY_HEARS = b.comment("A player whose talk or shout reached nobody is told so above the hotbar.")
                .define("tellWhenNobodyHears", true);
        SHORTCUTS = b.comment("One-line commands for chat channels, \"name=channel\": /g <text> says one line in global without",
                        "switching (the same as /ch global <text>). Each is offered only to players who may talk on its channel",
                        "(a staff channel's never reaches the others' completion). Channels: talk, shout, faction, team, and those",
                        "another mod adds (CamaCraft Social: global, staff, party). Empty: /ch alone. Read when commands are",
                        "registered (a server start, /reload). A name another mod's command already has is left out, with a",
                        "warning naming that mod: pick another name for it here.")
                .defineListAllowEmpty("shortcutCommands", DEFAULT_SHORTCUTS, o -> o instanceof String);
        b.pop();
    }

    public static boolean localChat() {
        if (!net.camacraft.camafy.patch.Patches.isOn("local_chat")) return false;
        if ("false".equals(System.getProperty("camafy.localChat"))) return false;
        return ConfigUtil.getOr(LOCAL_CHAT, true);
    }

    public static int talkRange() {
        return ConfigUtil.getOr(TALK_RANGE, 64);
    }

    public static int shoutRange() {
        return ConfigUtil.getOr(SHOUT_RANGE, 192);
    }

    public static int shoutCooldownSeconds() {
        return ConfigUtil.getOr(SHOUT_COOLDOWN_SECONDS, 15);
    }

    /** The prefix that sends one message to {@code channel}, or "" for none. */
    public static String prefix(ChatChannel channel) {
        return switch (channel) {
            case SHOUT -> ConfigUtil.getOr(SHOUT_PREFIX, "!");
            case FACTION -> ConfigUtil.getOr(FACTION_PREFIX, "#");
            case TEAM -> ConfigUtil.getOr(TEAM_PREFIX, "@");
            case TALK -> ConfigUtil.getOr(TALK_PREFIX, ".");
            case SPECTATORS -> "";
        };
    }

    public static boolean channelTags() {
        return ConfigUtil.getOr(CHANNEL_TAGS, true);
    }

    public static boolean advancementsNearby() {
        return ConfigUtil.getOr(ADVANCEMENTS_NEARBY, true);
    }

    public static boolean emotesNearby() {
        return ConfigUtil.getOr(EMOTES_NEARBY, true);
    }

    public static boolean tellWhenNobodyHears() {
        return ConfigUtil.getOr(TELL_WHEN_NOBODY_HEARS, true);
    }

    /** The one-line commands by default: names no mod of the CamaCraft pack has (SecurityCraft has /sc). */
    static final java.util.List<String> DEFAULT_SHORTCUTS = java.util.List.of("g=global", "staff=staff", "pc=party");

    /** {@code [chat] shortcutCommands}: "name=channel" one-line commands (0.1.152). */
    @SuppressWarnings("unchecked")
    public static java.util.List<String> shortcuts() {
        java.util.List<? extends String> l = ConfigUtil.getOr(SHORTCUTS, DEFAULT_SHORTCUTS);
        return (java.util.List<String>) l;
    }
}
