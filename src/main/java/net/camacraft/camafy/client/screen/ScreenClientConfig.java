package net.camacraft.camafy.client.screen;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * {@code [screens]} of {@code camafy-client.toml} (0.1.139): what this client does with the pictures a server's
 * screens show from links.
 *
 * @since 0.1.139
 */
public final class ScreenClientConfig {
    private static ForgeConfigSpec.BooleanValue LINK_IMAGES;
    private static ForgeConfigSpec.IntValue CACHE_HOURS;

    private ScreenClientConfig() {}

    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Screens a server sends (Camafy's server screens).").push("screens");
        LINK_IMAGES = b.comment(
                        "Pictures a server's screen shows from a link (an https address) are fetched by this client from that address,",
                        "which tells the picture's host this computer's address, as a link opened in a browser would. Off: such pictures",
                        "are never fetched and a plain frame stands in their place (pictures from resource packs are still shown).")
                .define("linkImages", true);
        CACHE_HOURS = b.comment(
                        "Hours a picture fetched from a link is kept on disk (camafy/cache/link-images) before it is fetched again.")
                .defineInRange("linkImageCacheHours", 24, 1, 720);
        b.pop();
    }

    /** {@code screens.linkImages} (default true). */
    public static boolean linkImages() {
        return ConfigUtil.getOr(LINK_IMAGES, true);
    }

    /** {@code screens.linkImageCacheHours} (default 24). */
    public static int cacheHours() {
        return ConfigUtil.getOr(CACHE_HOURS, 24);
    }
}
