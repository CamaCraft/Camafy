package net.camacraft.camafy.client.weather.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeFogRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiMutableFogRenderParam;

/** The Distant Horizons half of {@link LodFog}: its fog pass asks before each frame, and gets thinner fog or none. */
final class LodFogImpl {
    private LodFogImpl() {
    }

    static void bind() {
        DhApi.events.bind(DhApiBeforeFogRenderEvent.class, new Before());
    }

    private static final class Before extends DhApiBeforeFogRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<EventParam> event) {
            float thin = LodFog.thinNow();
            if (thin <= 0F) return;
            LodFog.thinned++;
            if (thin >= 0.995F) {
                event.cancelEvent();
                return;
            }
            DhApiMutableFogRenderParam fog = event.value.getFogRenderParam();
            float keep = 1F - thin;
            fog.setFarFogMinThickness(fog.getFarFogMinThickness() * keep);
            fog.setFarFogMaxThickness(fog.getFarFogMaxThickness() * keep);
            fog.setHeightFogMinThickness(fog.getHeightFogMinThickness() * keep);
            fog.setHeightFogMaxThickness(fog.getHeightFogMaxThickness() * keep);
        }
    }
}
