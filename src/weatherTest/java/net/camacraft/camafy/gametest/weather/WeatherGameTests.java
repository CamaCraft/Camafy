package net.camacraft.camafy.gametest.weather;

import io.netty.buffer.Unpooled;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.weather.BackgroundMode;
import net.camacraft.camafy.weather.CellSpec;
import net.camacraft.camafy.weather.LocalWeather;
import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.ServerWeatherCell;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherEvent;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.Wind;
import net.camacraft.camafy.weather.WindProvider;
import net.camacraft.camafy.weather.impl.CellImpl;
import net.camacraft.camafy.weather.impl.CellState;
import net.camacraft.camafy.weather.impl.CellSyncPacket;
import net.camacraft.camafy.weather.impl.LevelWeather;
import net.camacraft.camafy.weather.impl.ServerWeatherEvents;
import net.camacraft.camafy.weather.impl.WeatherEffects;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * DEV ONLY (src/weatherTest): local weather on a real server. Each test runs in its own batch,
 * because they share the overworld's background weather and cells, and leaves both as it found
 * them (no cells, clear background, {@code doWeatherCycle} off as the gametest server has it).
 * Run with {@code gradlew runGameTestServer -PweatherTests}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class WeatherGameTests {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy/weather-test");
    /** A 3×3 stone floor; a structure block loads it one block up, so the floor is at relative y 1 and the air above it at y 2. */
    private static final String FLOOR = "weather_floor";

    // ---- helpers ------------------------------------------------------------------------------

    private static LevelWeather weather(GameTestHelper helper) {
        return LevelWeather.of(helper.getLevel());
    }

    /** A clean slate: no cells, clear background (flags and levels), weather cycle off. */
    private static void reset(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        weather(helper).clearNow();
        weather(helper).calm(0);
        level.setWeatherParameters(24000, 0, false, false);
        level.setRainLevel(0);
        level.setThunderLevel(0);
        setCycle(level, false);
        Weathers.setBackgroundMode(BackgroundMode.VANILLA);
        Wind.setBaseProvider(WindProvider.CALM);
        WeatherHooks.slot(level).clearContext();
    }

    private static void setCycle(ServerLevel level, boolean on) {
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(on, level.getServer());
    }

    private static ServerWeatherCell spawn(GameTestHelper helper, WeatherType type, double x, double z) {
        ServerWeatherCell cell = Weathers.spawn(helper.getLevel(), CellSpec.of(type).at(x, z).fullIntensity().velocity(0, 0));
        if (cell == null) throw new IllegalStateException("spawn of " + type.id() + " was cancelled");
        return cell;
    }

    private static void check(GameTestHelper helper, boolean ok, String what) {
        if (!ok) helper.fail(what);
    }

    private static void near(GameTestHelper helper, double actual, double expected, double tolerance, String what) {
        if (Math.abs(actual - expected) > tolerance) {
            helper.fail(String.format(Locale.ROOT, "%s: expected %.4f, got %.4f", what, expected, actual));
        }
    }

    /** Runs the test body now, always resetting afterwards; succeeds if it didn't fail. */
    private static void run(GameTestHelper helper, Consumer<GameTestHelper> body) {
        reset(helper);
        try {
            body.accept(helper);
        } finally {
            reset(helper);
        }
        helper.succeed();
    }

    private static void command(ServerLevel level, BlockPos at, String command) {
        CommandSourceStack source = level.getServer().createCommandSourceStack()
                .withLevel(level).withPosition(Vec3.atBottomCenterOf(at)).withPermission(4).withSuppressedOutput();
        level.getServer().getCommands().performPrefixedCommand(source, command);
    }

    // ---- tests ----------------------------------------------------------------------------------

    /** The registry: the example and test types are there, ids are unique, builder defaults follow the rain. */
    @GameTest(template = FLOOR, batch = "camafy_weather_registry")
    public static void registry(GameTestHelper helper) {
        run(helper, h -> {
            check(h, Weathers.type(Camafy.id("dev_sandstorm")).isPresent() && Weathers.type(Camafy.id("dev_storm")).isPresent(), "dev types registered");
            boolean threw = false;
            try {
                Weathers.register(WeatherType.builder(Camafy.id("dev_storm")).build());
            } catch (IllegalStateException e) {
                threw = true;
            }
            check(h, threw, "a duplicate id is refused");
            near(h, DevWeathers.STORM.profile().skyDarkening(), 2.0, 1e-6, "storm darkening defaults to rain + thunder");
            check(h, DevWeathers.STORM.clearedBySleep() && !DevWeathers.SANDSTORM.clearedBySleep(), "sleep clears rain types only by default");
        });
    }

    /** Per-position queries: inside one cell, inside another, where they overlap (priority), outside, at the edge. */
    @GameTest(template = FLOOR, batch = "camafy_weather_queries")
    public static void queriesInsideOutsideOverlap(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            double x = base.getX() + 0.5, y = base.getY(), z = base.getZ() + 0.5;
            spawn(h, DevWeathers.TEST_RAIN, x, z);              // radius 8, core 4
            spawn(h, DevWeathers.TEST_DRY, x + 10, z);          // overlaps x+2 .. x+8, priority 5

            LocalWeather rainOnly = Weathers.at(level, x - 2, y, z);
            near(h, rainOnly.rainLevel(), 1.0, 1e-4, "rain level inside the rain cell");
            check(h, rainOnly.isRaining() && rainOnly.cells().size() == 1, "raining inside the rain cell, one cell there");

            LocalWeather dryOnly = Weathers.at(level, x + 14, y, z);
            near(h, dryOnly.rainLevel(), 0.0, 1e-4, "rain level inside the dry cell");
            check(h, dryOnly.has(DevWeathers.TEST_DRY.id()) && !dryOnly.has(DevWeathers.TEST_RAIN.id()), "only the dry cell there");

            // x+5: rain at 1-edge (smoothstep of (8-5)/4 = 0.84), dry at (8-5)/4 = 0.84 too; dry is on top.
            LocalWeather overlap = Weathers.at(level, x + 5, y, z);
            check(h, overlap.cells().size() == 2, "both cells at the overlap");
            check(h, overlap.dominant() != null && overlap.dominant().cell().typeId().equals(DevWeathers.TEST_DRY.id()), "the higher priority dominates");
            float ri = overlap.intensity(DevWeathers.TEST_RAIN.id()), di = overlap.intensity(DevWeathers.TEST_DRY.id());
            near(h, overlap.rainLevel(), ri * (1 - di), 1e-4, "overlap: rain blended up, then dry blended down");

            LocalWeather outside = Weathers.at(level, x - 30, y, z);
            check(h, outside.cells().isEmpty() && outside.rainLevel() == 0.0F, "nothing outside, background clear");

            // Half-way through the falloff (8 × 0.5 = 4 blocks wide): smoothstep(0.5) = 0.5.
            near(h, Weathers.intensity(level, BlockPos.containing(x - 6, y, z), DevWeathers.TEST_RAIN.id()), 0.5, 0.13, "edge intensity");
            near(h, Weathers.at(level, x - 6, y, z).intensity(DevWeathers.TEST_RAIN.id()), 0.5, 1e-3, "edge intensity, exact point");

            // Height: a cell covers every height by default.
            check(h, Weathers.at(level, x, y + 150, z).isRaining(), "a full-height cell covers the sky above");
        });
    }

    /** isRainingAt / isSnowingAt follow the cell locally and the background elsewhere; the weather context follows the entity. */
    // setupTicks: the sky light over a freshly placed test structure settles a few ticks later, and
    // vanilla's isRainingAt (canSeeSky) reads it.
    @GameTest(template = FLOOR, batch = "camafy_weather_raining_at", setupTicks = 20)
    public static void isRainingAtLocalVsBackground(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos open = h.absolutePos(new BlockPos(1, 2, 1));
            BlockPos roofed = h.absolutePos(new BlockPos(0, 2, 0));
            h.setBlock(new BlockPos(0, 3, 0), Blocks.STONE);
            BlockPos far = open.offset(20, 0, 0);
            double cx = open.getX() + 0.5, cz = open.getZ() + 0.5;

            check(h, level.canSeeSky(open), "the test needs open sky: run it on the flat gametest world (level-type=minecraft:flat)");
            check(h, !level.isRainingAt(open), "clear background, no cell: dry");
            ServerWeatherCell rain = spawn(h, DevWeathers.TEST_RAIN, cx, cz);
            check(h, level.isRainingAt(open), "rain cell: isRainingAt true in the open");
            check(h, !level.isRainingAt(roofed), "rain cell: dry under a roof");
            check(h, !level.isRainingAt(far), "rain cell elsewhere: dry outside it");
            check(h, !level.isRaining(), "no context on the server: the background (clear)");
            check(h, Weathers.withContext(level, open, level::isRaining), "context at the cell: isRaining true");

            ArmorStand stand = h.spawn(EntityType.ARMOR_STAND, new BlockPos(1, 2, 1));
            WeatherHooks.enterEntity(level, stand);
            boolean underCell = level.isRaining();
            WeatherHooks.exit(level);
            check(h, underCell, "an entity being ticked under the cell sees rain");

            // A cell that doesn't rain stops the background's rain where it is.
            rain.remove();
            level.setWeatherParameters(0, 6000, true, false);
            level.setRainLevel(1.0F);
            check(h, level.isRainingAt(open), "background rain, no cell: raining");
            ServerWeatherCell dry = spawn(h, DevWeathers.TEST_DRY, cx, cz);
            check(h, !level.isRainingAt(open), "background rain, dry cell: not raining under it");
            check(h, level.isRainingAt(far), "background rain elsewhere");
            dry.remove();
            level.setWeatherParameters(24000, 0, false, false);
            level.setRainLevel(0.0F);

            // Snow: in a cold biome the cell's rain falls as snow; a SNOW cell snows anywhere.
            spawn(h, DevWeathers.TEST_RAIN, cx, cz);
            BlockPos lo = h.absolutePos(new BlockPos(-2, -2, -2)), hi = h.absolutePos(new BlockPos(4, 4, 4));
            String box = lo.getX() + " " + lo.getY() + " " + lo.getZ() + " " + hi.getX() + " " + hi.getY() + " " + hi.getZ();
            command(level, open, "fillbiome " + box + " minecraft:snowy_plains");
            check(h, !level.isRainingAt(open) && Weathers.isSnowingAt(level, open), "rain cell in a snowy biome: snowing, not raining");
            command(level, open, "fillbiome " + box + " minecraft:desert");
            check(h, !level.isRainingAt(open) && !Weathers.isSnowingAt(level, open), "rain cell in a desert: nothing falls");
            command(level, open, "fillbiome " + box + " minecraft:plains");
            weather(h).clearNow();
            spawn(h, DevWeathers.TEST_SNOW, cx, cz);
            check(h, !level.isRainingAt(open) && Weathers.isSnowingAt(level, open), "SNOW cell over plains: snowing");
            check(h, Weathers.at(level, open).precipitation() == Precipitation.SNOW, "precipitation reported as snow");
            weather(h).clearNow();

            // Snow lines (0.1.64): a forced kind with vanilla's line follows the temperature, as vanilla's rain or snow does
            spawn(h, DevWeathers.TEST_LINE_SNOW, cx, cz);
            check(h, level.isRainingAt(open) && !Weathers.isSnowingAt(level, open), "forced snow with a snow line over plains: rain");
            check(h, Weathers.precipitationAt(level, open) == Precipitation.RAIN, "precipitationAt says rain");
            weather(h).clearNow();
            spawn(h, DevWeathers.TEST_LINE_RAIN, cx, cz);
            check(h, level.isRainingAt(open), "forced rain with a snow line over plains: rain");
            command(level, open, "fillbiome " + box + " minecraft:snowy_plains");
            check(h, !level.isRainingAt(open) && Weathers.isSnowingAt(level, open), "forced rain with a snow line in a snowy biome: snow");
            command(level, open, "fillbiome " + box + " minecraft:desert");
            check(h, level.isRainingAt(open), "forced rain with a snow line still falls in a desert (too warm to snow)");
            command(level, open, "fillbiome " + box + " minecraft:plains");
            weather(h).clearNow();
        });
    }

    /** Drift moves a cell and the index follows it; a frozen weather cycle holds it still. */
    @GameTest(template = FLOOR, batch = "camafy_weather_drift")
    public static void driftAndIndex(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            double x = base.getX() + 0.5, z = base.getZ() + 0.5;
            ServerWeatherCell cell = Weathers.spawn(level, CellSpec.of(DevWeathers.TEST_RAIN).at(x, z).fullIntensity().velocity(0.5, 0));
            LevelWeather lw = weather(h);
            setCycle(level, true);
            for (int i = 0; i < 400; i++) lw.tick();   // 200 blocks east, across the 128-block index buckets
            near(h, cell.x(), x + 200, 1e-6, "drifted 0.5 blocks per tick for 400 ticks");
            check(h, Weathers.intensity(level, BlockPos.containing(x + 200, base.getY(), z), DevWeathers.TEST_RAIN.id()) > 0.99F, "found at its new place");
            check(h, Weathers.intensity(level, base, DevWeathers.TEST_RAIN.id()) == 0.0F, "gone from its old place");
            setCycle(level, false);
            for (int i = 0; i < 40; i++) lw.tick();
            near(h, cell.x(), x + 200, 1e-6, "doWeatherCycle off: it stands still");
        });
    }

    /** Fade in, lifetime, expiry (with its event), fade out, removal; a frozen cycle stops the clock but not the fade. */
    @GameTest(template = FLOOR, batch = "camafy_weather_lifetime")
    public static void lifetimeFadeAndExpiry(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            LevelWeather lw = weather(h);
            List<WeatherEvent.Cause> ends = new ArrayList<>();
            Consumer<WeatherEvent.CellEnd> listener = e -> ends.add(e.getCause());
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, WeatherEvent.CellEnd.class, listener);
            try {
                ServerWeatherCell cell = Weathers.spawn(level, CellSpec.of(DevWeathers.TEST_RAIN).at(base.getX(), base.getZ()).duration(60).velocity(0, 0));
                setCycle(level, true);
                for (int i = 0; i < 10; i++) lw.tick();
                near(h, cell.fade(), 0.5, 1e-4, "half faded in after 10 of 20 ticks");
                for (int i = 0; i < 49; i++) lw.tick();
                check(h, !cell.ending() && cell.remaining() == 1, "alive for its 60 ticks");
                lw.tick();
                check(h, cell.ending() && ends.equals(List.of(WeatherEvent.Cause.EXPIRED)), "ended at 60 ticks, cause EXPIRED");
                for (int i = 0; i < 19; i++) lw.tick();
                check(h, lw.byId(cell.id()) != null, "still fading out");
                lw.tick();
                check(h, lw.byId(cell.id()) == null, "removed once faded out");

                ServerWeatherCell frozen = Weathers.spawn(level, CellSpec.of(DevWeathers.TEST_RAIN).at(base.getX(), base.getZ()).duration(10).velocity(0, 0));
                setCycle(level, false);
                for (int i = 0; i < 40; i++) lw.tick();
                check(h, !frozen.ending() && frozen.remaining() == 10 && frozen.fade() == 1.0F, "cycle off: the clock stops, the fade-in completes");
            } finally {
                MinecraftForge.EVENT_BUS.unregister(listener);
            }
        });
    }

    /** The spawner over 5 × 20 simulated days: its rate, and the biome, dimension and count rules. */
    @GameTest(template = FLOOR, batch = "camafy_weather_spawning", timeoutTicks = 400)
    public static void naturalSpawnRate(GameTestHelper helper) {
        run(helper, h -> {
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            LevelWeather lw = weather(h);
            List<Vec3> anchors = List.of(Vec3.atBottomCenterOf(base));
            int checks = 20 * 24000 / 200;
            int total = 0;
            for (long seed = 1; seed <= 5; seed++) {
                lw.clearNow();
                lw.reseed(20260927L * seed);
                for (int i = 0; i < checks; i++) lw.spawnCheck(anchors);
                int spawned = count(lw, DevWeathers.TEST_SPAWNER), desert = count(lw, DevWeathers.TEST_DESERT_ONLY),
                        nether = count(lw, DevWeathers.TEST_NETHER_ONLY), capped = count(lw, DevWeathers.TEST_CAPPED);
                LOGGER.info("Spawner, 20 days (seed {}): test_spawner {} (expected 120), desert-only {}, nether-only {}, capped {}",
                        seed, spawned, desert, nether, capped);
                check(h, desert == 0, "dry-biome weather never starts on plains");
                check(h, nether == 0, "nether weather never starts in the overworld");
                check(h, capped == 3, "maxPerDimension caps live cells, got " + capped);
                total += spawned;
            }
            // 12000 checks at 6 per day = 0.05 each: mean 600, sd 23.9; ±3 sd.
            LOGGER.info("Spawner, 100 days: test_spawner {} (expected 600)", total);
            check(h, total >= 528 && total <= 672, "about 6 per day for 100 days, got " + total);
        });
    }

    /**
     * Far rolls (0.1.38): a type with {@code farDistance} starts out to that distance, evenly over the ring's area, in
     * unloaded chunks too, and no chunk is loaded for it.
     */
    @GameTest(template = FLOOR, batch = "camafy_weather_far", timeoutTicks = 400)
    public static void farStartsLoadNothing(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            LevelWeather lw = weather(h);
            lw.clearNow();
            lw.reseed(20261013L);
            Vec3 anchor = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(1, 2, 1)));
            int loadedBefore = level.getChunkSource().getLoadedChunksCount();
            long t0 = System.nanoTime();
            DevWeathers.farOn = true;
            try {
                for (int i = 0; i < 2400; i++) lw.spawnCheck(List.of(anchor));
            } finally {
                DevWeathers.farOn = false;
            }
            double ms = (System.nanoTime() - t0) / 1.0E6;
            int loadedAfter = level.getChunkSource().getLoadedChunksCount();
            int n = 0, near = 0, unloaded = 0;
            double sum = 0, max = 0;
            for (WeatherCell c : lw.cells()) {
                if (c.type() != DevWeathers.TEST_FAR) continue;
                n++;
                double d = Math.hypot(c.x() - anchor.x, c.z() - anchor.z);
                sum += d;
                max = Math.max(max, d);
                if (d < 191.0) near++;
                if (level.getChunkSource().getChunkNow((int) Math.floor(c.x()) >> 4, (int) Math.floor(c.z()) >> 4) == null) unloaded++;
            }
            double mean = n > 0 ? sum / n : 0;
            LOGGER.info("Far starts: {} cells in 2400 checks ({} ms), {} nearer than 192, {} in unloaded chunks, mean distance {} (even over the area: ~2010), max {}, chunks loaded {} -> {}",
                    n, Math.round(ms), near, unloaded, Math.round(mean), Math.round(max), loadedBefore, loadedAfter);
            lw.clearNow();
            check(h, n > 600, "about 1000 far starts (50 a day), got " + n);
            check(h, near == 0, "a far roll never starts within the near range, got " + near);
            check(h, unloaded > n * 0.9, "most far starts are in unloaded chunks, got " + unloaded + " of " + n);
            check(h, max <= 3001.0, "no start past farDistance, got " + max);
            check(h, mean > 1850.0 && mean < 2150.0, "starts spread evenly over the ring's area (mean ~2010), got " + mean);
            check(h, loadedAfter <= loadedBefore + 2, "far rolls load no chunks, " + loadedBefore + " -> " + loadedAfter);
        });
    }

    private static int count(LevelWeather lw, WeatherType type) {
        int n = 0;
        for (WeatherCell c : lw.cells()) if (c.type() == type) n++;
        return n;
    }

    /** What is saved comes back: cells, positions, lives, data, and the id counter. */
    @GameTest(template = FLOOR, batch = "camafy_weather_save")
    public static void saveAndReload(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            LevelWeather lw = weather(h);
            check(h, level.getDataStorage().get(tag -> null, LevelWeather.DATA_NAME) == lw, "the state is the level's saved data");
            CompoundTag data = new CompoundTag();
            data.putString("mirage", "oasis");
            ServerWeatherCell a = Weathers.spawn(level, CellSpec.of(DevWeathers.TEST_RAIN).at(base.getX() + 0.25, base.getZ() - 3.5)
                    .radius(33).duration(777).strength(0.75F).velocity(0.1, -0.2).data(data));
            ServerWeatherCell b = spawn(h, DevWeathers.TEST_FOG, base.getX() + 50, base.getZ());
            b.end();
            CompoundTag saved = lw.save(new CompoundTag());
            lw.clearNow();
            check(h, lw.cells().isEmpty(), "cleared");
            lw.readFrom(saved);
            check(h, lw.cells().size() == 2, "two cells back");
            CellImpl a2 = lw.byId(a.id()), b2 = lw.byId(b.id());
            check(h, a2 != null && b2 != null, "same ids");
            check(h, a2.typeId().equals(DevWeathers.TEST_RAIN.id()) && a2.x() == a.x() && a2.z() == a.z() && a2.radius() == 33
                    && a2.remaining() == 777 && a2.strength() == 0.75F && a2.velocityX() == 0.1 && a2.velocityZ() == -0.2
                    && a2.seed() == a.seed() && "oasis".equals(a2.data().getString("mirage")), "cell A as saved");
            check(h, b2.ending() && b2.fade() == 1.0F, "cell B still ending");
            ServerWeatherCell c = spawn(h, DevWeathers.TEST_RAIN, base.getX(), base.getZ());
            check(h, c.id() > Math.max(a.id(), b.id()), "ids keep counting after a reload");
        });
    }

    /** The wind field sums the base wind and the cells' winds; Camafy's push adds wind × drag × intensity. */
    @GameTest(template = FLOOR, batch = "camafy_weather_wind")
    public static void windSums(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            double x = base.getX() + 0.5, y = base.getY() + 0.5, z = base.getZ() + 0.5;
            Wind.setBaseProvider((l, px, py, pz) -> new Vec3(1, 0, 0));
            spawn(h, DevWeathers.TEST_WIND, x, z);   // 4 m/s toward yaw 0 (south, +Z)
            Vec3 inside = Wind.at(level, x, y, z), outside = Wind.at(level, x + 40, y, z), edge = Wind.at(level, x - 6, y, z);
            near(h, inside.x, 1, 1e-9, "base wind inside");
            near(h, inside.z, 4, 1e-6, "cell wind inside");
            near(h, outside.z, 0, 1e-9, "no cell wind outside");
            near(h, outside.x, 1, 1e-9, "base wind outside");
            near(h, edge.z, 2, 1e-3, "half the cell wind half-way through the falloff");

            ItemEntity item = new ItemEntity(level, x, y + 1, z, new ItemStack(Items.FEATHER));
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            WeatherEffects.windPush(level, weather(h).cells(), false);
            Vec3 v = item.getDeltaMovement();
            // (1, 0, 4) m/s = (0.05, 0, 0.2) blocks/tick, × drag 0.02 × intensity 1; horizontal only.
            near(h, v.x, 0.001, 1e-6, "item pushed east by the base wind");
            near(h, v.z, 0.004, 1e-6, "item pushed south by the cell wind");
            near(h, v.y, 0.0, 1e-9, "items are pushed horizontally");
            item.discard();
        });
    }

    /** The sync packet survives encoding: cells with and without data, removals, flags. */
    @GameTest(template = FLOOR, batch = "camafy_weather_codec")
    public static void syncPacketCodec(GameTestHelper helper) {
        run(helper, h -> {
            CompoundTag data = new CompoundTag();
            data.putInt("seedOffset", 42);
            // (a growing cell: its radius rate, 0.1.16, travels too; a ramping one: its strength target and rate, 0.1.60)
            CellState a = new CellState(7L, 3, DevWeathers.STORM.id(), DevWeathers.STORM.profile(), 120.5, -33.25, 0.05, -0.02,
                    150.0, 0.125, 0.3F, 0.9F, 0.6F, 0.002F, 0.4F, false, 1234, 987654321L, data);
            CellState b = new CellState(9L, 0, ResourceLocation.fromNamespaceAndPath("othermod", "unknown"), DevWeathers.TEST_DRY.profile(), -5, 6, 0, 0,
                    8.0, 0.0, 0.5F, 1.0F, 1.0F, 0.0F, 1.0F, true, 5, -1L, null);
            CellSyncPacket out = new CellSyncPacket(ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"), true, false, List.of(a, b), new long[]{1, 2, 99});
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            out.encode(buf);
            CellSyncPacket in = CellSyncPacket.decode(buf);
            check(h, buf.readableBytes() == 0, "every byte read");
            check(h, in.dimension().equals(out.dimension()) && in.reset() && !in.frozen(), "header");
            check(h, Arrays.equals(in.removals(), out.removals()), "removals");
            check(h, in.upserts().size() == 2 && in.upserts().get(0).equals(a), "cell with data: " + in.upserts().get(0));
            check(h, in.upserts().get(0).radiusRate() == 0.125, "the radius rate came through: " + in.upserts().get(0).radiusRate());
            check(h, in.upserts().get(1).equals(b), "cell without data, unknown type: " + in.upserts().get(1));
        });
    }

    /**
     * The merged /weather: vanilla's rain and thunder as before; clear ends cells (everywhere or over you),
     * clears the background and calms the dimension; the added forms start, list and end cells.
     */
    @GameTest(template = FLOOR, batch = "camafy_weather_command")
    public static void weatherCommand(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            ServerLevelData data = (ServerLevelData) level.getLevelData();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            LevelWeather lw = weather(h);

            command(level, base, "weather rain 600");
            check(h, data.isRaining() && !data.isThundering() && data.getRainTime() == 600 && data.getClearWeatherTime() == 0, "/weather rain 600");
            command(level, base, "weather thunder 700");
            check(h, data.isRaining() && data.isThundering() && data.getThunderTime() == 700, "/weather thunder 700");
            command(level, base, "weather clear 100");
            check(h, !data.isRaining() && !data.isThundering() && data.getClearWeatherTime() == 100, "/weather clear 100 clears the background");
            check(h, lw.isCalm() && lw.calmRemaining() == 100, "/weather clear 100 calms for 100 ticks, got " + lw.calmRemaining());
            command(level, base, "weather clear");
            check(h, !data.isRaining() && data.getClearWeatherTime() >= 12000 && lw.calmRemaining() >= 12000, "/weather clear (sampled duration) calms as long");
            lw.calm(0);
            check(h, !lw.isCalm(), "calm(0) ends a calm");

            command(level, base, "weather camafy:test_rain 1200 " + base.getX() + " " + base.getY() + " " + base.getZ() + " 10");
            check(h, lw.cells().size() == 1, "/weather <type> <duration> <pos> <radius> starts a cell");
            CellImpl first = lw.cells().get(0);
            check(h, first.radius() == 10 && first.remaining() == 1200 && Math.abs(first.x() - (base.getX() + 0.5)) < 1e-9, "with the given radius, duration and position");
            command(level, base.offset(30, 0, 0), "weather test_fog");
            check(h, lw.cells().size() == 2 && lw.cells().get(1).typeId().equals(DevWeathers.TEST_FOG.id())
                    && lw.cells().get(1).radius() == 8, "/weather <bare path> at the executor, the type's own size");
            command(level, base, "weather nosuchmod:nothing");
            check(h, lw.cells().size() == 2, "an unknown type starts nothing");
            command(level, base, "weather test_rain 300 here");
            check(h, lw.cells().size() == 3 && lw.cells().get(2).remaining() == 300, "/weather <type> <duration> here");
            command(level, base, "weather test_rain all");
            check(h, lw.cells().size() == 3, "/weather <type> all starts one per player: none on a test server");
            command(level, base, "weather rain here");
            check(h, lw.cells().size() == 4 && lw.cells().get(3).type().profile().rain() >= 0.2F, "/weather rain here starts the rain-like local type");
            command(level, base, "weather here");
            command(level, base, "weather list");

            command(level, base, "weather clear 100 here");
            check(h, first.ending() && lw.cells().get(2).ending() && lw.cells().get(3).ending() && !lw.cells().get(1).ending(),
                    "/weather clear <duration> here ends the cells over you only");
            check(h, data.getClearWeatherTime() == 100 && lw.calmRemaining() == 100, "and clears the background and calms");
            command(level, base, "weather clear test_fog");
            check(h, lw.cells().get(1).ending(), "/weather clear <type>");
            command(level, base, "weather test_rain");
            command(level, base.offset(30, 0, 0), "weather test_rain");
            command(level, base, "weather clear test_rain here");
            check(h, lw.cells().get(4).ending() && !lw.cells().get(5).ending(), "/weather clear <type> here");
            command(level, base, "weather clear all");
            check(h, lw.cells().stream().allMatch(CellImpl::ending), "/weather clear all ends every cell");
            command(level, base, "weather rain 600 all");
            check(h, data.isRaining() && data.getRainTime() == 600 && !lw.isCalm(), "/weather rain <duration> all is vanilla's rain and ends the calm");
        });
    }

    /** A calm (/weather clear <duration>) stops natural spawning until it runs out; commands still start cells. */
    @GameTest(template = FLOOR, batch = "camafy_weather_calm")
    public static void calmStopsNaturalWeather(GameTestHelper helper) {
        run(helper, h -> {
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            LevelWeather lw = weather(h);
            List<Vec3> anchors = List.of(Vec3.atBottomCenterOf(base));
            lw.reseed(20261001L);
            lw.calm(100);
            for (int i = 0; i < 400; i++) lw.spawnCheck(anchors);
            check(h, lw.cells().isEmpty(), "nothing starts on its own during a calm, got " + lw.cells().size());
            command(h.getLevel(), base, "weather test_rain");
            check(h, lw.cells().size() == 1, "a command still starts a cell during a calm");
            lw.calm(0);
            for (int i = 0; i < 400; i++) lw.spawnCheck(anchors);
            check(h, count(lw, DevWeathers.TEST_SPAWNER) > 0, "spawning resumes once the calm ends");
        });
    }

    /** Sleeping ends the cells over the sleepers that sleep clears; a thunder cell makes its own night for sleeping. */
    @GameTest(template = FLOOR, batch = "camafy_weather_sleep")
    public static void sleeping(GameTestHelper helper) {
        run(helper, h -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            LevelWeather lw = weather(h);
            ServerWeatherCell rainHere = spawn(h, DevWeathers.TEST_RAIN, base.getX(), base.getZ());
            ServerWeatherCell fogHere = spawn(h, DevWeathers.TEST_FOG, base.getX(), base.getZ());
            ServerWeatherCell rainFar = spawn(h, DevWeathers.TEST_RAIN, base.getX() + 60, base.getZ());
            int ended = lw.sleptThrough(List.of(base));
            check(h, ended == 1 && rainHere.ending() && !fogHere.ending() && !rainFar.ending(), "only the rain over the sleeper ends");

            long time = level.getDayTime();
            try {
                level.setDayTime(6000);   // noon
                ServerWeatherCell storm = spawn(h, DevWeathers.TEST_THUNDER, base.getX() - 60, base.getZ());
                check(h, !ServerWeatherEvents.isDayAt(level, base.offset(-60, 0, 0)), "under a local thunderstorm: night enough to sleep");
                check(h, ServerWeatherEvents.isDayAt(level, base), "next to it: day");
                check(h, Weathers.isThunderingAt(level, base.offset(-60, 0, 0)) && !Weathers.isThunderingAt(level, base), "thundering locally");
                storm.remove();
            } finally {
                level.setDayTime(time);
            }
        });
    }

    /** A type's entity effect runs for entities inside its cells, not outside. */
    @GameTest(template = FLOOR, batch = "camafy_weather_effects")
    public static void entityEffect(GameTestHelper helper) {
        run(helper, h -> {
            BlockPos base = h.absolutePos(new BlockPos(1, 2, 1));
            ArmorStand inside = h.spawn(EntityType.ARMOR_STAND, new BlockPos(1, 2, 1));
            ArmorStand outside = h.spawn(EntityType.ARMOR_STAND, new BlockPos(1, 2, 1));
            outside.teleportTo(base.getX() + 20.5, base.getY(), base.getZ() + 0.5);
            DevWeathers.EFFECT_HITS.clear();
            spawn(h, DevWeathers.TEST_EFFECT, base.getX() + 0.5, base.getZ() + 0.5);
            LevelWeather lw = weather(h);
            for (int i = 0; i < 3; i++) lw.tick();
            check(h, DevWeathers.EFFECT_HITS.getOrDefault(inside.getUUID(), 0) == 3, "called every tick for the entity inside");
            check(h, !DevWeathers.EFFECT_HITS.containsKey(outside.getUUID()), "not for the one outside");
        });
    }

    /**
     * Background OFF: vanilla's cycle doesn't start rain on its own (on real ticks), /weather rain still
     * does; with VANILLA back, the same countdown starts it.
     */
    @GameTest(template = FLOOR, batch = "camafy_weather_background", timeoutTicks = 100)
    public static void backgroundOff(GameTestHelper helper) {
        reset(helper);
        ServerLevel level = helper.getLevel();
        ServerLevelData data = (ServerLevelData) level.getLevelData();
        BlockPos base = helper.absolutePos(new BlockPos(1, 2, 1));
        Weathers.setBackgroundMode(BackgroundMode.OFF);
        setCycle(level, true);
        level.setWeatherParameters(0, 3, false, false);   // vanilla would start rain in 3 ticks
        helper.startSequence()
                .thenExecuteAfter(8, () -> guarded(helper, () -> {
                    check(helper, !data.isRaining() && data.getRainTime() > 1000, "OFF: the natural cycle didn't start rain (rainTime " + data.getRainTime() + ")");
                    command(level, base, "weather rain 100");
                    check(helper, data.isRaining(), "OFF: /weather rain still starts rain");
                    command(level, base, "weather clear 1");
                    Weathers.setBackgroundMode(BackgroundMode.VANILLA);
                    level.setWeatherParameters(0, 3, false, false);
                }))
                .thenExecuteAfter(8, () -> guarded(helper, () ->
                        check(helper, data.isRaining(), "VANILLA: the same countdown starts rain")))
                .thenExecute(() -> reset(helper))
                .thenSucceed();
    }

    /** Resets the world's weather if a step fails, then lets the failure through. */
    private static void guarded(GameTestHelper helper, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            reset(helper);
            throw e;
        }
    }
}
