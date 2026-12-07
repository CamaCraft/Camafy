package net.camacraft.camafy.compat.waterframes;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code [waterframes]} in camafy-common.toml (patch {@code waterframes_links}, 0.1.144): the sites WaterFrames 3's
 * frames, TVs and projectors may show. Read at each check, so a value changed in the file holds from the next saved link
 * on (the host list is parsed again only when it changed).
 */
public final class WaterFramesLinksConfig {
    /** WaterFrames 2's own default list (its {@code [waterframes.permissions.whitelist] urls}). */
    static final List<String> DEFAULT_HOSTS = List.of(
            "imgur.com", "gyazo.com", "prntscr.com", "tinypic.com", "puu.sh", "pinimg.com", "photobucket.com",
            "staticflickr.com", "flic.kr", "tenor.co", "tenor.com", "gfycat.com", "giphy.com", "gph.is", "gifbin.com",
            "i.redd.it", "media.tumblr.com", "twimg.com", "githubusercontent.com", "googleusercontent.com",
            "googleapis.com", "wikimedia.org", "ytimg.com", "youtube.com", "youtu.be", "twitch.tv", "twitter.com",
            "x.com", "soundcloud.com", "kick.com", "streamable.com", "srrapero720.me", "fbcdn.net", "drive.google.com");

    static ForgeConfigSpec.BooleanValue ENABLED;
    static ForgeConfigSpec.BooleanValue BLACKLIST;
    static ForgeConfigSpec.ConfigValue<List<? extends String>> HOSTS;

    private static List<? extends String> lastHosts;
    private static List<String> lastParsed = parse(DEFAULT_HOSTS);

    private WaterFramesLinksConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("WaterFrames 3 (patch waterframes_links): the sites frames, TVs and projectors may show. The server checks a link",
                        "when a player saves it (the frame's screen, a playlist entry, a bound remote, /waterframes edit); a link that",
                        "isn't allowed is not saved, the block keeps the link it had, and the player is told why. Links already on",
                        "blocks are left alone. Staff with the permission camafy.waterframes.anylink (operators, level 2) may save",
                        "any link. The URL box of a player who may not shows such a link as not allowed.")
                .push("waterframes");
        ENABLED = b.comment("Check links against the list. false: every link WaterFrames itself takes is saved.")
                .define("enabled", true);
        BLACKLIST = b.comment("false: only links to the listed sites are allowed. true: the listed sites are refused and every other",
                        "site is allowed. Either way a link without a website (a local file, a bare path, an unreadable link) is",
                        "refused, and WaterMedia's own water:// links are allowed.")
                .define("blacklistMode", false);
        HOSTS = b.comment("The sites, as host names: imgur.com covers imgur.com and every subdomain of it (i.imgur.com), i.redd.it",
                        "covers i.redd.it and its subdomains only. No https://, paths or *. The default is WaterFrames 2's own list.")
                .defineListAllowEmpty("hosts", DEFAULT_HOSTS, o -> o instanceof String s && !s.isBlank());
        b.pop();
    }

    /** The rules that hold now (the defaults until the file has loaded). */
    public static WaterFramesLinks.Rules rules() {
        boolean enabled = ENABLED == null || ConfigUtil.getOr(ENABLED, true);
        boolean blacklist = BLACKLIST != null && ConfigUtil.getOr(BLACKLIST, false);
        List<? extends String> hosts = HOSTS == null ? DEFAULT_HOSTS : ConfigUtil.getOr(HOSTS, DEFAULT_HOSTS);
        List<String> parsed;
        synchronized (WaterFramesLinksConfig.class) {
            if (hosts != lastHosts) {
                lastParsed = parse(hosts == null ? DEFAULT_HOSTS : hosts);
                lastHosts = hosts;
            }
            parsed = lastParsed;
        }
        return new WaterFramesLinks.Rules(enabled, blacklist, parsed);
    }

    /**
     * The list's entries as host names: trimmed, lower case, a leading {@code *.} or {@code .} taken off; an entry that
     * still holds a scheme, a path, a port, a space or a {@code *} is left out with a warning (it could never match).
     */
    static List<String> parse(List<? extends String> raw) {
        List<String> out = new ArrayList<>(raw.size());
        for (String s : raw) {
            if (s == null) continue;
            String h = s.trim().toLowerCase(Locale.ROOT);
            if (h.startsWith("*.")) h = h.substring(2);
            while (h.startsWith(".")) h = h.substring(1);
            while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
            if (h.isEmpty() || h.length() > 253 || h.contains("/") || h.contains(":") || h.contains(" ") || h.contains("*") || h.contains("@")) {
                Camafy.LOGGER.warn("[Camafy] [waterframes] hosts: '{}' is not a host name (no https://, paths, ports or *), left out", s);
                continue;
            }
            if (!out.contains(h)) out.add(h);
        }
        return List.copyOf(out);
    }
}
