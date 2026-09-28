package net.camacraft.camafy.gametest.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.weather.AmbientSound;
import net.camacraft.camafy.client.weather.ClientWeathers;
import net.camacraft.camafy.client.weather.WeatherRenderer;
import net.camacraft.camafy.client.weather.WeatherView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * DEV ONLY: the client half of the example weathers. The sandstorm tints the sky, clouds and fog
 * sandy, pulls the fog in to 24 blocks at its core, adds a faint sand haze over the screen and a
 * howling loop heard from 96 blocks away; the storm only pulls the fog in a little (vanilla's own
 * rain, thunder, darkness and lightning do the rest, locally).
 */
@Mod.EventBusSubscriber(modid = Camafy.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class DevWeatherRenderers {
    private static final Vec3 SAND = new Vec3(0.80, 0.66, 0.42);

    private DevWeatherRenderers() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        ClientWeathers.register(Camafy.id("dev_sandstorm"), new WeatherRenderer() {
            @Override
            public Vec3 skyColor(WeatherView view, Vec3 color) {
                return color.lerp(SAND.scale(0.5 + 0.5 * brightness(color)), view.intensity() * 0.8);
            }

            @Override
            public Vec3 cloudColor(WeatherView view, Vec3 color) {
                return color.lerp(SAND, view.intensity() * 0.6);
            }

            @Override
            public void fogColor(WeatherView view, ViewportEvent.ComputeFogColor event) {
                float t = view.intensity() * 0.85F;
                event.setRed(Mth.lerp(t, event.getRed(), (float) SAND.x * 0.9F));
                event.setGreen(Mth.lerp(t, event.getGreen(), (float) SAND.y * 0.9F));
                event.setBlue(Mth.lerp(t, event.getBlue(), (float) SAND.z * 0.9F));
            }

            @Override
            public void fog(WeatherView view, ViewportEvent.RenderFog event) {
                float t = view.intensity();
                event.setFarPlaneDistance(Mth.lerp(t, event.getFarPlaneDistance(), 24.0F));
                event.setNearPlaneDistance(Mth.lerp(t, event.getNearPlaneDistance(), 0.0F));
            }

            @Override
            public void renderOverlay(WeatherView view, GuiGraphics graphics, float partialTick, int width, int height) {
                int alpha = (int) (view.intensity() * (view.exposed() ? 60 : 20));
                if (alpha > 0) graphics.fill(0, 0, width, height, alpha << 24 | 0xC8A060);
            }

            @Override
            public AmbientSound ambientSound() {
                return new AmbientSound(SoundEvents.AMBIENT_BASALT_DELTAS_LOOP.value(), 0.8F, 1.3F, 96.0);
            }
        });
        ClientWeathers.register(Camafy.id("dev_storm"), new WeatherRenderer() {
            @Override
            public void fog(WeatherView view, ViewportEvent.RenderFog event) {
                event.setFarPlaneDistance(event.getFarPlaneDistance() * (1.0F - 0.35F * view.intensity()));
            }
        });
    }

    private static double brightness(Vec3 c) {
        return Math.max(c.x, Math.max(c.y, c.z));
    }
}
