package net.camacraft.camafy.client.weather.dh;

import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.client.weather.WeatherFog;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.patch.Patches;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;

import java.util.Locale;

/**
 * Patch {@code dh_weather_fog_terrain} (0.1.143): in a weather's fog with Distant Horizons nothing past the fog shows
 * through it. With a heavy fog closing the view to 14 blocks, Embeddium's fog occlusion stopped its section search
 * at the fog's end (its {@code getEffectiveRenderDistance}: the shader fog's end when the fog colour is opaque), so no
 * chunk past about 15 blocks was drawn, while DH's LODs begin only where DH fades the vanilla terrain into them (some
 * 100 blocks out on a wide window): between the two nothing was drawn at all, and with DH's passes over the frame that
 * band was not the fog colour but a dark grey, with the fogged tops of nearer trees standing out of it as white
 * streaks. While a weather's fog is in effect and DH is running, the section search goes out to the render distance
 * as in clear weather (the chunks past the fog are drawn whole in the fog's colour, as DH's LODs behind them are), and
 * DH's LOD fog takes the colour the frame's own fog has (captured after the sky, before DH draws).
 *
 * <p>No DH type is named here. The search costs what it costs in clear weather; the colour is one array copy a frame.
 */
public final class DhWeatherFogTerrain {
    public static final String PATCH = "dh_weather_fog_terrain";
    /** The harness's live overrides of the two parts (null: the patch decides). */
    public static volatile Boolean harnessOcclusion, harnessColour;
    private static final boolean DH = ModPresence.isLoaded("distanthorizons");
    private static Boolean on;
    private static final float[] frameColour = new float[4];
    private static boolean haveColour;
    private static int keptFrames, colouredFrames;

    private DhWeatherFogTerrain() {}

    /** Client setup, with DH's weather fog. */
    static void init() {
        if (!DH || !patchOn()) return;
        MinecraftForge.EVENT_BUS.addListener(DhWeatherFogTerrain::onStage);
    }

    private static boolean patchOn() {
        Boolean c = on;
        if (c == null) on = c = Patches.isOn(PATCH);
        return c;
    }

    private static boolean part(Boolean override) {
        return override != null ? override : patchOn();
    }

    private static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        float[] c = RenderSystem.getShaderFogColor();
        System.arraycopy(c, 0, frameColour, 0, 4);
        haveColour = true;
    }

    /**
     * For Embeddium's section search ({@code mixin.client.embeddium.EmbeddiumWeatherFogOcclusionMixin}): whether its
     * fog occlusion stands down this frame (a weather's fog is in effect and DH is running).
     */
    public static boolean keepTerrainPastFog() {
        if (!DH || !part(harnessOcclusion)) return false;
        if (!WeatherFog.active() || DistantHorizonsWeatherFog.ownFog() == null) return false;
        keptFrames++;
        return true;
    }

    /** For DH's before-fog event: the frame's fog colour while a weather's fog is in effect, or null (DH's own). */
    static float[] lodFogColour() {
        if (!haveColour || !part(harnessColour)) return null;
        colouredFrames++;
        return frameColour;
    }

    /** For the harness: "occlusion kept n colour n last r,g,b,a". */
    public static String describe() {
        return String.format(Locale.ROOT, "occlusion %d colour %d last %.3f,%.3f,%.3f,%.3f", keptFrames, colouredFrames,
                frameColour[0], frameColour[1], frameColour[2], frameColour[3]);
    }
}
