package net.camacraft.camafy.gametest.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.weather.CellWind;
import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.SpawnRules;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.WindEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.Tags;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * DEV ONLY (src/weatherTest, compiled in only with -PweatherTests, never published): two example
 * local weathers side by side, and the small fixed-size types the gametests use.
 * <ul>
 *   <li>{@code camafy:dev_sandstorm}: dry biomes only. No rain (it stops rain where it blows), a
 *   darker, sandy sky and short sandy fog (see {@code DevWeatherRenderers}), wind blowing out of it
 *   that pushes items, arrows and boats, drifting with the base wind.</li>
 *   <li>{@code camafy:dev_storm}: a local vanilla thunderstorm (rain or snow by biome, lightning,
 *   darkness), drifting slowly, with a cyclone's wind.</li>
 * </ul>
 * Try them in a dev client: {@code gradlew runClient -PweatherTests}, then
 * {@code /weather dev_storm} and {@code /weather dev_sandstorm 6000 ~ ~ ~ 80}.
 */
@Mod.EventBusSubscriber(modid = Camafy.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class DevWeathers {
    public static WeatherType SANDSTORM, STORM;
    public static WeatherType TEST_RAIN, TEST_DRY, TEST_SNOW, TEST_FOG, TEST_THUNDER, TEST_WIND, TEST_EFFECT;
    /** Forced rain and forced snow with vanilla's snow line (0.1.64). */
    public static WeatherType TEST_LINE_RAIN, TEST_LINE_SNOW;
    public static WeatherType TEST_SPAWNER, TEST_DESERT_ONLY, TEST_NETHER_ONLY, TEST_CAPPED, TEST_FAR;
    /** {@link #TEST_FAR} starts only while its test runs. */
    public static volatile boolean farOn;

    /** Entity effect calls per entity (the entity-effect test reads it). */
    public static final Map<UUID, Integer> EFFECT_HITS = new ConcurrentHashMap<>();

    private DevWeathers() {}

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        SANDSTORM = Weathers.register(WeatherType.builder(Camafy.id("dev_sandstorm"))
                .precipitation(Precipitation.NONE)
                .skyDarkening(0.6F)
                .priority(5)
                .radius(64, 128).falloff(0.35F)
                .duration(2400, 6000).fade(200, 300)
                .drift(2, 5, WeatherType.Drift.WITH_WIND)
                .wind(CellWind.outflow(10))
                .windEffects(WindEffects.vanillaDrag().withPlayers(0.03F).withMobs(0))
                .spawns(SpawnRules.builder().perDay(3).biomes(Tags.Biomes.IS_DRY).maxPerDimension(4).build())
                .build());
        STORM = Weathers.register(WeatherType.builder(Camafy.id("dev_storm"))
                .thunderstorm()
                .priority(10)
                .radius(96, 192)
                .duration(6000, 12000).fade(200, 400)
                .drift(1, 3, WeatherType.Drift.RANDOM)
                .wind(CellWind.vortex(8, 2))
                .spawns(SpawnRules.builder().perDay(2).biomes(b -> b.value().hasPrecipitation()).maxPerDimension(6).build())
                .build());

        // Fixed sizes and lives for the gametests; no natural spawning unless a test asks.
        TEST_RAIN = Weathers.register(test("test_rain").rain(1).build());
        TEST_DRY = Weathers.register(test("test_dry").precipitation(Precipitation.NONE).priority(5).build());
        TEST_SNOW = Weathers.register(test("test_snow").rain(1).precipitation(Precipitation.SNOW).build());
        TEST_LINE_RAIN = Weathers.register(test("test_line_rain").rain(1).precipitation(Precipitation.RAIN).snowLine(Precipitation.VANILLA_SNOW_LINE).build());
        TEST_LINE_SNOW = Weathers.register(test("test_line_snow").rain(1).precipitation(Precipitation.SNOW).snowLine(Precipitation.VANILLA_SNOW_LINE).build());
        TEST_FOG = Weathers.register(test("test_fog").overlay().skyDarkening(0.5F).build());
        TEST_THUNDER = Weathers.register(test("test_thunder").thunderstorm().build());
        TEST_WIND = Weathers.register(test("test_wind").overlay().wind(CellWind.uniform(4, 0)).windEffects(WindEffects.NONE.withItems(0.02F)).build());
        TEST_EFFECT = Weathers.register(test("test_effect").overlay()
                .entityEffect(LivingEntity.class, 1, (level, entity, cell, intensity) -> EFFECT_HITS.merge(entity.getUUID(), 1, Integer::sum))
                .build());
        TEST_SPAWNER = Weathers.register(test("test_spawner").overlay().radius(2, 2)
                .spawns(SpawnRules.builder().perDay(6).dimensions(l -> true).maxPerDimension(1_000_000).minSpacing(0).distance(0, 0).build())
                .build());
        TEST_DESERT_ONLY = Weathers.register(test("test_desert_only").overlay().radius(2, 2)
                .spawns(SpawnRules.builder().perDay(50).dimensions(l -> true).biomes(Tags.Biomes.IS_DRY).minSpacing(0).distance(0, 0).build())
                .build());
        TEST_NETHER_ONLY = Weathers.register(test("test_nether_only").overlay().radius(2, 2)
                .spawns(SpawnRules.builder().perDay(50).dimensions(Level.NETHER).minSpacing(0).distance(0, 0).build())
                .build());
        TEST_CAPPED = Weathers.register(test("test_capped").overlay().radius(2, 2)
                .spawns(SpawnRules.builder().perDay(50).dimensions(l -> true).maxPerDimension(3).minSpacing(0).distance(0, 0).build())
                .build());
        TEST_FAR = Weathers.register(test("test_far").overlay().radius(2, 2)
                .spawns(SpawnRules.builder().perDay(50).dimensions(l -> farOn).maxPerDimension(1_000_000).minSpacing(0).distance(0, 192)
                        .farDistance(() -> 3000.0, () -> 1.0).build())
                .build());
    }

    private static WeatherType.Builder test(String path) {
        return WeatherType.builder(Camafy.id(path)).radius(8, 8).falloff(0.5F).fade(20, 20).duration(1200, 1200);
    }
}
