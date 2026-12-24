package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Particle Rain's drops are the rain round a weather cell (patch {@code particle_rain_local_rain}, 0.1.158).
 *
 * <p>Particle Rain 4.x (the main pack's) turns the game's own rain and snow sheet off ({@code renderDefaultRain},
 * {@code renderDefaultSnow}) and draws drops and flakes of its own, blown by its wind and tinted by the water's colour
 * of the biome. Round a weather cell Camafy drew the game's sheet itself ({@link LocalPrecipitation}: each column at the
 * rain of its own position), and that sheet came back beside Particle Rain's drops: two rains at once, a straight grey
 * one and a slanted one in the biome's water colour (mint green in Biomes O' Plenty's rainforest). Where Particle Rain
 * has the game's rain (or snow) off, the sheet of that kind round a cell is no longer drawn, nor the game's splashes
 * where Particle Rain has them off ({@code doDefaultSplashing}); the rain sound plays at Particle Rain's volume, as it
 * does away from cells.
 *
 * <p>Particle Rain decides only at the camera whether it rains ({@code getRainLevel} above 0) and spawns as many drops
 * in light rain as in heavy. Round a cell each drop or flake (its particles that fall with the weather: rain, heavy
 * rain, snow, heavy snow, splatters, ripples) is kept with the chance of the rain level at its column
 * ({@code LocalPrecipitation.level}: the cell's precipitation intensity times its rain, the background's where no cell
 * rains), so the drops thin out towards a cell's edge as the sheet did, and give way where a weather draws a rain of its
 * own ({@code WeatherRenderer.replacesVanillaPrecipitation}: acid rain, hail), across the same soft edge its own sheet
 * fades in over. Where no cell has a say Particle Rain is left as it is. Its fog, mist and dust are never touched.
 * Nothing falls above the clouds (0.1.168): Particle Rain spawns its drops in a sphere round the camera at any height
 * unless its own {@code doSpawnHeightLimit} is on (off by default), so it rained round a player flying over a storm.
 * Hook: {@code mixin.client.weather.ParticleRainLocalRainMixin} at the end of {@code CustomParticle}'s constructor, which
 * takes a drop out before it is drawn. {@code -Dcamafy.particleRainLocalRain=false} turns it off.
 *
 * @since 0.1.158
 */
public final class ParticleRainLocalRain {
    public static final String PATCH = "particle_rain_local_rain";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final MethodType GETTER = MethodType.methodType(Object.class, Object.class);
    /** Ticks between two reads of Particle Rain's settings (its config screen may change them). */
    private static final int REFRESH = 20;
    private static final int NEVER = Integer.MIN_VALUE;

    private static volatile boolean resolved;
    private static boolean active;
    private static MethodHandle getConfig, compat, sound, renderDefaultRain, renderDefaultSnow, doDefaultSplashing, rainVolume;
    private static MethodHandle particleData, dataWeather, dataPrecipitation;

    private static volatile int readAt = NEVER;
    private static volatile boolean drawsRain, drawsSnow, splashes = true;
    private static volatile float volume = -1.0F;

    /** The game's own rain level, read on the client tick: drops are born on another thread under AsyncParticles. */
    private static volatile float background;

    private ParticleRainLocalRain() {
    }

    /** Whether the patch is on, Particle Rain is there and its members were found. */
    static boolean active() {
        if (!resolved) resolve();
        return active;
    }

    private static synchronized void resolve() {
        if (resolved) return;
        try {
            if ("false".equalsIgnoreCase(System.getProperty("camafy.particleRainLocalRain")) || !Patches.isOn(PATCH)
                    || !ModList.get().isLoaded("particlerain")) {
                return;
            }
            ClassLoader loader = ParticleRainLocalRain.class.getClassLoader();
            Class<?> manager = Class.forName("pigcart.particlerain.config.ConfigManager", false, loader);
            Class<?> config = Class.forName("pigcart.particlerain.config.ConfigData", false, loader);
            Class<?> compatOptions = Class.forName("pigcart.particlerain.config.ConfigData$CompatibilityOptions", false, loader);
            Class<?> soundOptions = Class.forName("pigcart.particlerain.config.ConfigData$SoundOptions", false, loader);
            Class<?> particle = Class.forName("pigcart.particlerain.particle.CustomParticle", false, loader);
            Class<?> data = Class.forName("pigcart.particlerain.config.ParticleData", false, loader);
            Class<?> weather = Class.forName("pigcart.particlerain.config.ParticleData$Weather", false, loader);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            getConfig = lookup.findStatic(manager, "getConfig", MethodType.methodType(config)).asType(MethodType.methodType(Object.class));
            compat = lookup.findGetter(config, "compat", compatOptions).asType(GETTER);
            sound = lookup.findGetter(config, "sound", soundOptions).asType(GETTER);
            renderDefaultRain = lookup.findGetter(compatOptions, "renderDefaultRain", boolean.class).asType(MethodType.methodType(boolean.class, Object.class));
            renderDefaultSnow = lookup.findGetter(compatOptions, "renderDefaultSnow", boolean.class).asType(MethodType.methodType(boolean.class, Object.class));
            doDefaultSplashing = lookup.findGetter(compatOptions, "doDefaultSplashing", boolean.class).asType(MethodType.methodType(boolean.class, Object.class));
            rainVolume = lookup.findGetter(soundOptions, "rainVolume", float.class).asType(MethodType.methodType(float.class, Object.class));
            particleData = lookup.findGetter(particle, "data", data).asType(GETTER);
            dataWeather = lookup.findGetter(data, "weather", weather).asType(GETTER);
            dataPrecipitation = lookup.findGetter(data, "precipitation", java.util.ArrayList.class).asType(GETTER);
            active = true;
            LOGGER.info("[Camafy] Particle Rain {}: its drops are the rain round a weather cell; the game's sheet of the rain and snow it draws"
                    + " stands down there (patch {}, -Dcamafy.particleRainLocalRain=false)",
                    ModList.get().getModContainerById("particlerain").map(c -> c.getModInfo().getVersion().toString()).orElse("?"), PATCH);
        } catch (Throwable t) {
            active = false;
            LOGGER.warn("[Camafy] Particle Rain's settings or particles could not be read, the rain round a weather cell stays Camafy's: {}", t.toString());
        } finally {
            resolved = true;
        }
    }

    /** Particle Rain's settings again, at most every {@value #REFRESH} ticks. */
    private static void refresh() {
        int now = ClientWeatherHooks.ticks();
        int last = readAt;
        if (last != NEVER && now >= last && now - last < REFRESH) return;
        readAt = now;
        try {
            Object config = getConfig.invokeExact();
            if (config == null) return;
            Object c = compat.invokeExact(config);
            if (c != null) {
                drawsRain = !(boolean) renderDefaultRain.invokeExact(c);
                drawsSnow = !(boolean) renderDefaultSnow.invokeExact(c);
                splashes = (boolean) doDefaultSplashing.invokeExact(c);
            }
            Object s = sound.invokeExact(config);
            if (s != null) volume = (float) rainVolume.invokeExact(s);
        } catch (Throwable t) {
            drawsRain = drawsSnow = false;
            splashes = true;
            volume = -1.0F;
        }
    }

    /** Particle Rain draws the rain: the game's rain sheet round a cell stands down. */
    static boolean drawsRain() {
        if (!active()) return false;
        refresh();
        return drawsRain;
    }

    /** Particle Rain draws the snow: the game's snow sheet round a cell stands down. */
    static boolean drawsSnow() {
        if (!active()) return false;
        refresh();
        return drawsSnow;
    }

    /** Whether the game's own rain splashes are wanted round a cell (Particle Rain's {@code doDefaultSplashing}). */
    static boolean gameSplashes() {
        if (!active()) return true;
        refresh();
        return splashes;
    }

    /** The volume of the rain sound round a cell: Particle Rain's {@code rainVolume} for both sounds, as it plays them elsewhere. */
    static float rainVolume(float vanilla) {
        if (!active()) return vanilla;
        refresh();
        return volume >= 0.0F ? volume : vanilla;
    }

    /**
     * A particle of Particle Rain's just made ({@code CustomParticle}'s constructor): one that falls with the weather is
     * taken out again where a cell has a say and the rain level at its column says so (kept with that chance).
     */
    public static void spawned(Object particle) {
        if (!active() || !(particle instanceof Particle p)) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        AABB box = p.getBoundingBox();
        double x = (box.minX + box.maxX) * 0.5, y = box.minY, z = (box.minZ + box.maxZ) * 0.5;
        if (overTheClouds(level, y) && fallsWithTheWeather(particle)) {
            p.remove();
            return;
        }
        if (!(WeatherHooks.source(level) instanceof ClientWeatherState state) || state.isEmpty()) return;
        WeatherCell[] cells = state.candidates(x, z);
        if (cells.length == 0 || !fallsWithTheWeather(particle)) return;
        float v = LocalPrecipitation.level(state, x, y, z, 1.0F, background);
        if (v >= 1.0F) return;
        if (v <= 0.0F || ThreadLocalRandom.current().nextFloat() >= v) p.remove();
    }

    /**
     * Whether a drop born at this height comes from no cloud: over the cloud base, or at it while the camera is over it
     * (Particle Rain puts a drop that would start higher at the base when its height limit is on: a floor of drops under
     * a player flying over the clouds). A world without clouds has no such height.
     */
    private static boolean overTheClouds(ClientLevel level, double y) {
        float base = level.effects().getCloudHeight();
        if (Float.isNaN(base)) return false;
        if (y > base + 0.5) return true;
        return y >= base - 0.5 && Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().y > base;
    }

    /** Rain, heavy rain, snow, heavy snow, splatters, ripples: a particle that falls while it rains or snows. Its fog, mist and dust are not. */
    private static boolean fallsWithTheWeather(Object particle) {
        try {
            Object data = particleData.invokeExact(particle);
            if (data == null) return false;
            Object weather = dataWeather.invokeExact(data);
            if (!(weather instanceof Enum<?> e)) return false;
            String when = e.name();
            if (!when.equals("DURING_WEATHER") && !when.startsWith("ONLY_DURING")) return false;
            Object list = dataPrecipitation.invokeExact(data);
            if (!(list instanceof List<?> kinds) || kinds.contains(Biome.Precipitation.NONE)) return false;
            return kinds.contains(Biome.Precipitation.RAIN) || kinds.contains(Biome.Precipitation.SNOW);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Once a client tick on the render thread ({@code ClientWeatherHooks}): Particle Rain's settings and the game's own
     * rain level (the background) for the drops born until the next one. AsyncParticles runs the game's rain tick, and
     * with it Particle Rain's spawning, on a thread of its own, where the level's weather slot can't be asked.
     */
    static void clientTick(ClientLevel level) {
        if (!active()) return;
        refresh();
        background = Weathers.withoutContext(level, () -> level.getRainLevel(1.0F));
    }
}
