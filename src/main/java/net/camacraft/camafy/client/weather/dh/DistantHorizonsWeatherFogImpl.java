package net.camacraft.camafy.client.weather.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiFogFalloff;
import com.seibel.distanthorizons.api.interfaces.config.client.IDhApiFarFogConfig;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeFogRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiFogRenderParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiMutableFogRenderParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import net.camacraft.camafy.client.weather.WeatherFog;
import net.minecraft.util.Mth;

import java.util.Locale;

/**
 * The Distant Horizons half of {@link DistantHorizonsWeatherFog}: names DH's API, loaded only when DH is present
 * (and its API is 7 or newer, which brought the before-fog event). DH's fog start and end are shares of its LOD
 * render distance in blocks ({@code lodChunkRenderDistanceRadius * 16}: its fog shader divides the fragment's
 * distance by exactly that), not of its far clip plane.
 */
final class DistantHorizonsWeatherFogImpl {
    /** DH's own fog from its last before-fog event: start, end (blocks), min and max thickness, the radius. */
    private static volatile float[] own;
    private static volatile String last = "none";

    private DistantHorizonsWeatherFogImpl() {}

    /** @return false when this DH has no before-fog event */
    static boolean init() {
        if (DhApi.getApiMajorVersion() < 7) return false;
        DhApiEventRegister.on(DhApiBeforeFogRenderEvent.class, new DhApiBeforeFogRenderEvent() {
            @Override
            public void beforeRender(DhApiCancelableEventParam<EventParam> event) {
                if (event == null || event.value == null) return;
                DhApiMutableFogRenderParam fog = event.value.getFogRenderParam();
                if (fog == null) return;
                float radius = radius(event.value.getRenderParam());
                if (!(radius > 0.0F)) return;
                DhApiFogRenderParam original = event.value.getOriginalFogRenderParam();
                if (original != null) {
                    own = new float[]{original.getFarFogStartPercent() * radius, original.getFarFogEndPercent() * radius,
                            original.getFarFogMinThickness(), original.getFarFogMaxThickness(), radius};
                }
                float[] o = own;
                if (o == null) return;
                float[] b = WeatherFog.blend(o[0], o[1]);
                if (b == null) {
                    last = "own";
                    return;
                }
                float w = b[2];
                float start = Mth.clamp(b[0] / radius, 0.0F, 1.0F);
                float end = Mth.clamp(b[1] / radius, 0.0F, 1.0F);
                if (end <= start) end = Math.min(1.0F, start + 0.001F);
                fog.setFarFogFalloff(EDhApiFogFalloff.LINEAR);
                fog.setFarFogStartPercent(start);
                fog.setFarFogEndPercent(end);
                fog.setFarFogMinThickness(Mth.lerp(w, o[2], 0.0F));
                fog.setFarFogMaxThickness(Mth.lerp(w, o[3], 1.0F));
                fog.setFarFogDensity(1.0F);
                // patch dh_weather_fog_terrain: the LODs fog to the colour the frame's own fog has
                float[] c = DhWeatherFogTerrain.lodFogColour();
                if (c != null) fog.setFogColor(new java.awt.Color(Mth.clamp(c[0], 0.0F, 1.0F), Mth.clamp(c[1], 0.0F, 1.0F), Mth.clamp(c[2], 0.0F, 1.0F)));
                last = String.format(Locale.ROOT, "%.0f-%.0f w=%.3f own %.0f-%.0f", b[0], b[1], w, o[0], o[1]);
            }
        });
        return true;
    }

    /** DH's LOD render distance in blocks, what its fog percentages are shares of. */
    private static float radius(DhApiRenderParam render) {
        try {
            Integer chunks = DhApi.Delayed.configs.graphics().chunkRenderDistance().getValue();
            if (chunks != null && chunks > 0) return chunks * 16.0F;
        } catch (RuntimeException | LinkageError ignored) {
        }
        return render != null && render.farClipPlane > 0.0F ? render.farClipPlane : 0.0F;
    }

    static float[] ownFog() {
        float[] o = own;
        if (o != null) return o;
        // before DH's first fog event: its settings
        float radius = radius(null);
        if (!(radius > 0.0F)) return null;
        IDhApiFarFogConfig far = DhApi.Delayed.configs.graphics().fog().farFog();
        Float start = far.farFogStartDistance().getValue(), end = far.farFogEndDistance().getValue();
        Float min = far.farFogMinThickness().getValue(), max = far.farFogMaxThickness().getValue();
        if (start == null || end == null) return null;
        return new float[]{start * radius, end * radius, min == null ? 0.0F : min, max == null ? 1.0F : max, radius};
    }

    static String describe() {
        return last;
    }
}
