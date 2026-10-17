package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraftforge.client.event.ViewportEvent;

/**
 * The terrain fog the local weather pulled in during the current fog setup, for whoever sets fog after Forge's
 * event has been applied. Distant Horizons (its {@code enableVanillaFog} option, off by default) pushes vanilla's
 * fog to infinity at the end of every {@code FogRenderer.setupFog}, after the weather's fog had been applied, so a
 * weather that closed the view to 64 blocks had no fog at all with DH; and DH's LOD terrain drew with DH's own far
 * fog, so distant hills showed through the weather. {@code mixin.client.FogRendererDistantHorizonsMixin} puts the
 * weather fog back after DH, and {@link net.camacraft.camafy.client.weather.dh.DistantHorizonsWeatherFog} closes
 * DH's LOD fog in to the same distance. Switch {@code render.weatherFogWithDistantHorizons}.
 *
 * @since 0.1.41
 */
public final class WeatherFog {
    private static boolean active;
    private static float near, far;

    private WeatherFog() {}

    /** Called by the weather hooks after every {@code RenderFog} event, with whether a weather changed the fog. */
    static void afterEvent(ViewportEvent.RenderFog event, boolean changed) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;
        active = changed;
        near = event.getNearPlaneDistance();
        far = event.getFarPlaneDistance();
    }

    /** Whether the latest terrain fog setup carries a weather's fog, and the switch is on. */
    public static boolean active() {
        return active && CamafyClientConfig.weatherFogWithDistantHorizons();
    }

    /** Where that fog starts, blocks. */
    public static float near() {
        return near;
    }

    /** Where that fog is whole, blocks. */
    public static float far() {
        return far;
    }
}
