package net.camacraft.camafy.client.weather.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiFogFalloff;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeFogRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiMutableFogRenderParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import net.camacraft.camafy.client.weather.WeatherFog;
import net.minecraft.util.Mth;

/**
 * The Distant Horizons half of {@link DistantHorizonsWeatherFog}: names DH's API, loaded only when DH is present
 * (and its API is 7 or newer, which brought the before-fog event).
 */
final class DistantHorizonsWeatherFogImpl {
    private DistantHorizonsWeatherFogImpl() {}

    /** @return false when this DH has no before-fog event */
    static boolean init() {
        if (DhApi.getApiMajorVersion() < 7) return false;
        DhApiEventRegister.on(DhApiBeforeFogRenderEvent.class, new DhApiBeforeFogRenderEvent() {
            @Override
            public void beforeRender(DhApiCancelableEventParam<EventParam> event) {
                if (event == null || event.value == null || !WeatherFog.active()) return;
                DhApiRenderParam render = event.value.getRenderParam();
                DhApiMutableFogRenderParam fog = event.value.getFogRenderParam();
                if (fog == null) return;
                // DH's far fog is a share of its render radius (its far clip plane, in blocks)
                float radius = render != null && render.farClipPlane > 0.0F ? render.farClipPlane
                        : DhApi.Delayed.configs.graphics().chunkRenderDistance().getValue() * 16.0F;
                if (!(radius > 0.0F)) return;
                float start = Mth.clamp(WeatherFog.near() / radius, 0.0F, 1.0F);
                float end = Mth.clamp(WeatherFog.far() / radius, 0.0F, 1.0F);
                if (end <= start) end = Math.min(1.0F, start + 0.001F);
                fog.setFarFogFalloff(EDhApiFogFalloff.LINEAR);
                fog.setFarFogStartPercent(start);
                fog.setFarFogEndPercent(end);
                fog.setFarFogMinThickness(0.0F);
                fog.setFarFogMaxThickness(1.0F);
                fog.setFarFogDensity(1.0F);
            }
        });
        return true;
    }
}
