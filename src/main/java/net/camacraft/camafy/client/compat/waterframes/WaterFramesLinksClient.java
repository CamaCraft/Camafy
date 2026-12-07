package net.camacraft.camafy.client.compat.waterframes;

import net.camacraft.camafy.compat.waterframes.WaterFramesLinks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Objects;

/**
 * Patch {@code waterframes_links} (0.1.144), the client's part: WaterFrames 3's URL box shows a link the server would
 * refuse as not allowed ({@code mixin.client.waterframes.UrlFieldLinksMixin}: the box reads as invalid, so its add
 * button stays off, and its tooltip says why). The rules come from the server as a display's screen opens
 * ({@code camafy:waterframes}) and hold for that connection only; without them (a server without the patch) the box is
 * left as WaterFrames makes it. The server judges every link again whatever the box says. Client thread.
 */
public final class WaterFramesLinksClient {
    private static volatile WaterFramesLinks.ClientRules rules;
    private static volatile Object connection;
    private static String lastUrl;
    private static Component lastWhy;
    private static WaterFramesLinks.ClientRules lastRules;

    private WaterFramesLinksClient() {}

    public static void received(WaterFramesLinks.ClientRules m) {
        rules = m;
        connection = Minecraft.getInstance().getConnection();
    }

    /** Why the server would refuse {@code url} from this player, or null when it would take it (or nobody said). */
    public static Component why(String url) {
        WaterFramesLinks.ClientRules r = rules;
        if (r == null || r.anyLink() || url == null || url.isEmpty()) return null;
        if (connection != Minecraft.getInstance().getConnection()) {
            rules = null;
            return null;
        }
        if (r == lastRules && Objects.equals(url, lastUrl)) return lastWhy;
        WaterFramesLinks.Verdict v = WaterFramesLinks.judge(url, r.rules());
        Component out = null;
        if (v == WaterFramesLinks.Verdict.NO_SITE) {
            out = Component.translatableWithFallback("camafy.waterframes.links.box_no_site", "Only links to websites can be shown here.")
                    .withStyle(ChatFormatting.RED);
        } else if (v == WaterFramesLinks.Verdict.SITE_REFUSED) {
            String host = WaterFramesLinks.host(url);
            out = Component.translatableWithFallback("camafy.waterframes.links.box_refused", "Links from %s aren't allowed on this server.",
                    host == null ? "?" : host).withStyle(ChatFormatting.RED);
        }
        lastRules = r;
        lastUrl = url;
        lastWhy = out;
        return out;
    }

    public static boolean refused(String url) {
        return why(url) != null;
    }
}
