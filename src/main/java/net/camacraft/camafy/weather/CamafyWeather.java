package net.camacraft.camafy.weather;

import net.camacraft.camafy.weather.impl.InfluenceEvents;
import net.camacraft.camafy.weather.impl.ServerWeatherEvents;
import net.camacraft.camafy.weather.impl.WeatherNetwork;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Wires up local weather: the {@code camafy:weather} channel, the server tick and events, and the
 * {@code /weather} additions. With no weather type registered and no cell started, it costs a null
 * check in the weather getters and an empty loop per level tick.
 */
public final class CamafyWeather {
    private CamafyWeather() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(FMLJavaModLoadingContext context) {
        WeatherNetwork.register();
        ServerWeatherEvents.register(MinecraftForge.EVENT_BUS);
        InfluenceEvents.register(MinecraftForge.EVENT_BUS);
    }
}
