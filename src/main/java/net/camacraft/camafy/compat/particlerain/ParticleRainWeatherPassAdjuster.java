package net.camacraft.camafy.compat.particlerain;

import com.bawnorton.mixinsquared.adjuster.tools.AdjustableAnnotationNode;
import com.bawnorton.mixinsquared.adjuster.tools.AdjustableAtNode;
import com.bawnorton.mixinsquared.adjuster.tools.AdjustableInjectNode;
import com.bawnorton.mixinsquared.api.MixinAnnotationAdjuster;
import net.camacraft.camafy.patch.Patches;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Particle Rain 4.0.4 cancels the game's whole weather pass ({@code LevelRenderer.renderSnowAndRain}, from the head of the
 * method) when its config turns both vanilla rain and vanilla snow off, as the pack's does. 4.0.3 left the pass running and
 * only told each column it had no rain or snow ({@code nullifyRenderPrecipitation}, still in 4.0.4), so vanilla drew
 * nothing while everything else in the method still ran. The cancel also skips what other mods do inside the pass:
 * Camafy's local weather draws there ({@code mixin.client.LevelRendererWeatherMixin}, just before vanilla reads its rain
 * level, inside Oculus's weather phase), so More Weathers' hail, acid rain and blizzard sheets and the rain and snow round
 * a weather cell were gone with 4.0.4; so were the dimensions' own weather renderers ({@code DimensionSpecialEffects
 * .renderSnowAndRain}, which Forge asks at the head of the method: Twilight Forest's, Genesis' planets').
 *
 * <p>The cancel's {@code @Inject} (handler {@code cancelRender} in {@code pigcart.particlerain.mixin.render
 * .WeatherEffectRendererMixin}) is taken off here before Particle Rain's mixin is applied, so the pass runs as it did with
 * 4.0.3; vanilla's own rain and snow stay off through the per-column answer. Its changelog gives the cancel for Ecliptic
 * Seasons below 1.21.1, whose rain otherwise still drew: with Ecliptic Seasons loaded it is left in. Patch
 * {@code particle_rain_weather_pass} (needed by More Weathers), only with Particle Rain 4.0.x, and not with
 * {@code -Dcamafy.particleRainWeatherPass=false}. Registered in {@code
 * META-INF/services/com.bawnorton.mixinsquared.api.MixinAnnotationAdjuster}.
 *
 * @since 0.1.120
 */
public final class ParticleRainWeatherPassAdjuster implements MixinAnnotationAdjuster {
    private static final String MIXIN = "pigcart.particlerain.mixin.render.WeatherEffectRendererMixin";
    private static final String HANDLER = "cancelRender";

    @Override
    public AdjustableAnnotationNode adjust(List<String> targetClassNames, String mixinClassName, MethodNode handlerNode,
            AdjustableAnnotationNode annotationNode) {
        if (!MIXIN.equals(mixinClassName) || !HANDLER.equals(handlerNode.name)) return annotationNode;
        if (!(annotationNode instanceof AdjustableInjectNode inject) || !cancelsTheWeatherPass(inject)) return annotationNode;
        if (!Holder.ON) return annotationNode;
        LoggerFactory.getLogger("Camafy").info("[Camafy] Particle Rain {}: its cancel of the whole weather pass (WeatherEffectRendererMixin.{})"
                + " is taken out, so the local weather and the dimensions' weather renderers still draw; vanilla's rain and snow stay off"
                + " (patch particle_rain_weather_pass, -Dcamafy.particleRainWeatherPass=false)", version("particlerain"), HANDLER);
        return null; // MixinSquared drops an annotation adjusted to null: the handler is merged as a plain method, never called
    }

    /** The {@code @Inject} at the head of {@code renderSnowAndRain} that may cancel it (Particle Rain 4.0.4's). */
    private static boolean cancelsTheWeatherPass(AdjustableInjectNode inject) {
        if (!inject.getCancellable()) return false;
        boolean method = false;
        for (String m : inject.getMethod()) method |= m.contains("renderSnowAndRain") || m.contains("m_109703_"); // as written, or through the refmap
        if (!method) return false;
        for (AdjustableAtNode at : inject.getAt()) if (!"HEAD".equals(at.getValue())) return false;
        return true;
    }

    private static final class Holder {
        static final boolean ON = decide();
    }

    private static boolean decide() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.particleRainWeatherPass"))) return false;
        if (!Patches.isOn("particle_rain_weather_pass")) return false;
        String pr = version("particlerain");
        if (pr == null || !pr.startsWith("4.0.")) return false;
        if (version("eclipticseasons") != null) {
            LoggerFactory.getLogger("Camafy").info("[Camafy] Particle Rain {} with Ecliptic Seasons: its cancel of the weather pass is kept"
                    + " (made for Ecliptic Seasons); the local weather's own sheets are not drawn under it", pr);
            return false;
        }
        return true;
    }

    private static String version(String modId) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return null;
        ModFileInfo file = mods.getModFileById(modId);
        return file == null || file.getMods().isEmpty() ? null : file.getMods().get(0).getVersion().toString();
    }
}
