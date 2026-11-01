package net.camacraft.camafy.client.gui;

import net.camacraft.camafy.Camafy;
import net.minecraftforge.client.loading.ClientModLoader;
import net.minecraftforge.fml.ModLoader;

/**
 * Forge's own "mod failed to load" screen for a boot where a mod failed to construct, instead of vanilla's resource
 * pack rollback (0.1.58; {@code -Dcamafy.loadingErrorScreen=false} turns it off; mixin
 * {@code client.MinecraftLoadingFailureMixin}).
 *
 * <p>One mod that fails to construct leaves Forge's mod state broken for the rest of the JVM: every mod event after it
 * is refused, the one that adds the mods' resources included, so the first resource reload runs without any mod
 * assets. A mod whose renderers need its own model layers then throws in that reload (Tiny Takeover Backport in the
 * main pack: "No model for layer tiny_takeover_backport:pig_baby#main"), and vanilla rolls the resource packs back
 * (clearing the selected packs) or crashes. Either way Forge's {@code ClientModLoader.completeModLoading}, the one
 * call that shows its loading error screen, runs only on the reload's success path, so the player landed on the title
 * screen with mods missing and no word of it; a world opened there would offer to drop the missing mod's blocks. The
 * main pack hit this about one boot in six (2026-10-27): Create addons building sprite shifts on Forge's parallel
 * construction threads raced on catnip's {@code StitchedSprite} map.
 *
 * <p>Here the failed reload is a consequence, so the rollback is skipped and Forge's screen shown: it names the mod
 * and the cause, writes the {@code crash-*-fml.txt} dump and offers only to quit. Nothing changes while the loading
 * state is valid (a later reload that fails in a healthy game). Read from a system property, not Camafy's config: in
 * such a boot Camafy's config may never load.
 */
public final class LoadingFailures {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.loadingErrorScreen"));
    private static final int NOT_YET = 0, SHOWN = 1, COULD_NOT = 2;
    private static int state = NOT_YET;

    private LoadingFailures() {
    }

    /**
     * At the head of {@code Minecraft.rollbackResourcePacks}: true to skip the rollback. Every rollback of a broken boot is
     * skipped once Forge's screen is up, not only the first: Remove Reloading Screen (rrls 4.0.6) hands Forge's loading
     * overlay to vanilla's render once Forge's progress bar completes, and vanilla's has its own fade timer, so the same
     * failed reload is finished a second time; vanilla's rollback normally replaces that overlay first, and with it
     * skipped the second rollback took vanilla's crash branch (harness {@code boot_check} with
     * {@code -Dpackharness.failConstruct=true}, 2026-10-28).
     */
    public static boolean showForgeScreenInstead(Throwable reloadFailure) {
        if (FORCED_OFF || state == COULD_NOT || ModLoader.isLoadingStateValid()) return false;
        if (state == SHOWN) return true;
        Camafy.LOGGER.error("[Camafy] The resource reload failed after a mod failed to load (see \"Failed to create mod instance\""
                + " above): Forge refused every mod event since, mod assets included. Showing Forge's loading error screen"
                + " instead of rolling the resource packs back. Restart the game and don't open a world in this session"
                + " (-Dcamafy.loadingErrorScreen=false turns this off). The reload's own failure:", reloadFailure);
        try {
            state = ClientModLoader.completeModLoading() ? SHOWN : COULD_NOT;
        } catch (RuntimeException | LinkageError e) {
            Camafy.LOGGER.error("[Camafy] Forge's loading error screen couldn't be shown; vanilla's rollback goes on", e);
            state = COULD_NOT;
        }
        return state == SHOWN;
    }
}
