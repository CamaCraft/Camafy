package net.camacraft.camafy.client.weather.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.client.weather.ShaderPacks;
import net.camacraft.camafy.compat.ModPresence;
import org.joml.Matrix4f;

/**
 * Things drawn in the world behind Distant Horizons' LOD terrain ({@code render.weatherEffectsBehindDistantHorizons}).
 * DH draws its LODs into a framebuffer of its own and only copies their colour onto Minecraft's, so Minecraft's depth
 * buffer is empty wherever the LODs are and anything drawn afterwards out there (More Weathers' distant lightning
 * and the glow it lights the cloud with, drawn nearer than the far plane along its line of sight) came out on top of
 * LOD mountains that were nearer than it (the owner: "More Weathers appears to draw its lightning and flashes in
 * front of Distant Horizon's LODs instead of behind them"). Between {@link #begin} and {@link #end} the LODs' depth
 * (taken from DH's projection into the caller's) is written into the depth buffer, colour untouched, so a depth-tested
 * draw there is hidden behind LODs that are nearer and stays in front of those that are farther; Minecraft's own depth
 * is put back by {@code end}, so nothing after sees it. Backported Clouds does the same round the clouds, with no
 * Camafy; this is the copy for Camafy's mods.
 *
 * <p>Distant Horizons is optional: this class names no DH type; {@link DistantHorizonsDepthImpl} does, and is only
 * loaded when DH is. Off with an Oculus shader pack (DH's Iris path and the pack draw their own way), when DH hasn't
 * drawn this session yet, and with the switch off; {@code begin} then returns false and the caller draws as before.
 *
 * @since 0.1.42
 */
public final class DistantHorizonsDepth {
    private static volatile boolean ready;

    private DistantHorizonsDepth() {}

    /** Client setup: listens for DH's render parameters. */
    public static void init() {
        if (!ModPresence.isLoaded("distanthorizons")) return;
        try {
            DistantHorizonsDepthImpl.init();
            ready = true;
        } catch (Throwable t) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons LOD depth stands down: {}", t.toString());
        }
    }

    private static boolean active() {
        return ready && CamafyClientConfig.weatherEffectsBehindDistantHorizons() && !ShaderPacks.inUse();
    }

    /**
     * Writes the LODs' depth into the current depth buffer, for a draw with {@code projection} (the one the level
     * is drawn with: {@code RenderLevelStageEvent.getProjectionMatrix()}). Render thread, inside the level render.
     * Always pair with {@link #end()}.
     *
     * @return whether anything was written (false without DH, under a shader pack, or when the pass failed)
     */
    public static boolean begin(Matrix4f projection) {
        if (!active()) return false;
        try {
            return DistantHorizonsDepthImpl.begin(projection);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Puts Minecraft's own depth back after a {@link #begin} that returned true (harmless after one that didn't). */
    public static void end() {
        if (!ready) return;
        try {
            DistantHorizonsDepthImpl.end();
        } catch (RuntimeException | LinkageError ignored) {
        }
    }

    /** For the harness: the last pass's state ("no-dh", "off", "no-lods", "no-texture", "written", "failed"). */
    public static String lastPass() {
        if (!ready) return "no-dh";
        if (!active()) return "off";
        return DistantHorizonsDepthImpl.lastPass;
    }
}
