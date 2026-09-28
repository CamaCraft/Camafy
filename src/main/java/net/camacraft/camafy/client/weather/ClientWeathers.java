package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.Weathers;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client registration of weather visuals, and client-side lookups.
 * <pre>{@code
 * // FMLClientSetupEvent, or your client-only init
 * ClientWeathers.register(MyWeathers.SANDSTORM.id(), new SandstormRenderer());
 * }</pre>
 * The client knows only the cells near it (the server sends those within view distance); the
 * per-position queries in {@link Weathers} work on the client with them.
 */
public final class ClientWeathers {
    private static final Map<ResourceLocation, WeatherRenderer> RENDERERS = new ConcurrentHashMap<>();

    private ClientWeathers() {}

    /** Registers (or replaces) the visuals for a weather type. */
    public static void register(ResourceLocation typeId, WeatherRenderer renderer) {
        RENDERERS.put(Objects.requireNonNull(typeId), Objects.requireNonNull(renderer));
        ClientWeatherHooks.renderersChanged();
    }

    public static @Nullable WeatherRenderer renderer(ResourceLocation typeId) {
        return RENDERERS.get(typeId);
    }

    /** The cells the client knows in the level being played. */
    public static List<WeatherCell> cells() {
        var level = Minecraft.getInstance().level;
        return level == null ? List.of() : Weathers.cells(level);
    }

    /** The strongest intensity of cells of {@code typeId} at the camera, this frame. */
    public static float intensityAtCamera(ResourceLocation typeId) {
        return ClientWeatherHooks.intensityAtCamera(typeId);
    }
}
