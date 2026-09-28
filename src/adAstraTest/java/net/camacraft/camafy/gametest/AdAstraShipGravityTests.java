package net.camacraft.camafy.gametest;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.gravity.GravitySources;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.compat.vs.impl.AdAstraShipGravity;
import net.camacraft.camafy.compat.vs.impl.VsTyped;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.api.ships.properties.ChunkClaim;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;
import org.valkyrienskies.mod.common.config.DimensionParametersResolver;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Opt-in (-PadAstra): Ad Astra 1.15.21 and Valkyrien Skies 2.4.11 on Camafy's dev runtime, and
 * Camafy's Ad Astra gravity for VS ships in the real thing. First VS's parameter table as the
 * server started it (every Ad Astra dimension listed at Ad Astra's gravity on VS's 10 = 1 g
 * scale, the test datapack's own Mars-orbit entry and VS's own overworld entry left alone), then
 * real ships dropped at the same moment in the overworld, Earth orbit and on the Moon, then the
 * table again after a {@code /reload}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class AdAstraShipGravityTests {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy/test");
    private static final String FLOOR = "floor";

    /** Ad Astra's built-in planets and orbits, m/s² (its data/ad_astra/planets). */
    private static final Map<String, Double> AD_ASTRA = new LinkedHashMap<>();
    static {
        AD_ASTRA.put("earth_orbit", 0.0);
        AD_ASTRA.put("moon", 1.622);
        AD_ASTRA.put("moon_orbit", 0.0);
        AD_ASTRA.put("mars", 3.72076);
        AD_ASTRA.put("mars_orbit", 0.0);
        AD_ASTRA.put("venus", 8.87);
        AD_ASTRA.put("venus_orbit", 0.0);
        AD_ASTRA.put("mercury", 3.7);
        AD_ASTRA.put("mercury_orbit", 0.0);
        AD_ASTRA.put("glacio", 3.721);
        AD_ASTRA.put("glacio_orbit", 0.0);
    }
    /** The test datapack's own entry (src/adAstraTest/resources/data/camafy/vs_dimension_parameters). */
    private static final String PACK_DIMENSION = "mars_orbit";
    private static final double PACK_GRAVITY_Y = -5.0;

    /**
     * The ships are compared once the overworld one falls this fast (m/s), whatever the number
     * of ticks: VS's physics runs on its own thread, and on a fresh test server it steps far
     * fewer times than the game ticks at first, so physics time can't be read off the tick count.
     * All three are sampled in the same tick, so they have fallen for the same physics time.
     */
    private static final double COMPARE_AT_SPEED = 5.0;
    /** The Moon's gravity next to Earth's (VS's 10 m/s² on the overworld). */
    private static final double MOON_RATIO = 1.622 / 9.807;

    @GameTest(template = FLOOR)
    public static void vsTableHasAdAstraGravity(GameTestHelper helper) {
        String problems = tableProblems(helper.getLevel().getServer(), "at start");
        if (!problems.isEmpty()) helper.fail(problems);
        helper.succeed();
    }

    @GameTest(template = FLOOR, timeoutTicks = 3000)
    public static void shipsFallAtAdAstraGravity(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel orbit = server.getLevel(key("earth_orbit"));
        ServerLevel moon = server.getLevel(key("moon"));
        if (orbit == null || moon == null) {
            helper.fail("Ad Astra's dimensions aren't loaded (orbit " + orbit + ", moon " + moon + ")");
            return;
        }
        List<Drop> drops = new ArrayList<>();
        Drop home = Drop.build(helper, helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)).atY(150), "overworld", drops);
        Drop space = Drop.build(helper, orbit, new BlockPos(8, 150, 8), "earth_orbit", drops);
        Drop lunar = Drop.build(helper, moon, new BlockPos(8, 200, 8), "moon", drops);

        helper.startSequence()
                // VS loads a new ship a tick or so later; give the Moon's fresh terrain time too
                .thenWaitUntil(() -> {
                    for (Drop d : drops) d.demandReady(helper);
                })
                .thenExecute(() -> {
                    for (Drop d : drops) d.release();
                })
                .thenWaitUntil(() -> {
                    Vec3 v = home.ref.velocity();
                    helper.assertTrue(v != null && v.y <= -COMPARE_AT_SPEED, "the overworld ship is at " + v);
                    for (Drop d : drops) d.sample();
                })
                .thenExecute(() -> {
                    for (Drop d : drops) d.cleanup();
                    String problems = fallProblems(home, space, lunar);
                    if (!problems.isEmpty()) helper.fail(problems);
                })
                .thenExecute(() -> {
                    // /reload gives VS a fresh table; Camafy's entries must come back
                    server.reloadResources(server.getPackRepository().getSelectedIds()).join();
                    String problems = tableProblems(server, "after /reload");
                    if (!problems.isEmpty()) helper.fail(problems);
                })
                .thenSucceed();
    }

    private static String fallProblems(Drop home, Drop space, Drop lunar) {
        StringBuilder p = new StringBuilder();
        // From rest at constant acceleration, v^2 = 2 a d: the acceleration without knowing the
        // physics time (VS steps at 60 Hz, so it reads n / (n + 1) of the true value after n steps).
        double earthAccel = accel(home);
        double moonAccel = accel(lunar);
        double ratio = lunar.velocity.y / home.velocity.y;
        LOGGER.info("[Camafy/test] ships sampled together {} ticks after release: overworld fell {} m, now {} m/s ({} m/s^2);"
                        + " Earth orbit moved {} m, now {} m/s; Moon fell {} m, now {} m/s ({} m/s^2); Moon / overworld speed {}"
                        + " (Ad Astra's Moon {})",
                home.sampledAfter, fmt(home.fell()), fmt(home.velocity.y), fmt(earthAccel), fmt(-space.fell()), fmt(space.velocity.y),
                fmt(lunar.fell()), fmt(lunar.velocity.y), fmt(moonAccel), fmt(ratio), fmt(MOON_RATIO));
        for (Drop d : new Drop[]{home, space, lunar}) {
            LOGGER.info("[Camafy/test] {}: ShipRef.gravity() {}, Ships.shipGravity {}", d.name, d.gravity, Ships.shipGravity(d.level));
        }
        check(p, earthAccel > 8.5 && earthAccel < 10.5, "the overworld ship fell at " + fmt(earthAccel) + " m/s^2, not VS's 10");
        check(p, space.velocity.length() < 0.01 && Math.abs(space.fell()) < 0.01,
                "the ship in Earth orbit moved " + fmt(-space.fell()) + " m (" + space.velocity + " m/s)");
        check(p, Math.abs(ratio - MOON_RATIO) < 0.01, "the Moon ship fell at " + fmt(ratio) + " of the overworld's rate, not "
                + fmt(MOON_RATIO));
        check(p, Math.abs(lunar.fell() / home.fell() - MOON_RATIO) < 0.01, "the Moon ship fell " + fmt(lunar.fell() / home.fell())
                + " of the overworld's distance, not " + fmt(MOON_RATIO));
        check(p, near(home.gravity, -10.0), "overworld ShipRef.gravity() " + home.gravity);
        check(p, near(space.gravity, 0.0), "orbit ShipRef.gravity() " + space.gravity);
        check(p, near(lunar.gravity, -10.0 * 1.622 / 9.807), "Moon ShipRef.gravity() " + lunar.gravity);
        return p.toString();
    }

    private static double accel(Drop d) {
        return d.fell() > 0.0 ? d.velocity.y * d.velocity.y / (2.0 * d.fell()) : 0.0;
    }

    /** VS's parameter table and Camafy's readings for every Ad Astra dimension, the overworld and the rest. */
    private static String tableProblems(MinecraftServer server, String when) {
        StringBuilder p = new StringBuilder();
        Map<String, DimensionParametersResolver.Parameters> table = DimensionParametersResolver.INSTANCE.getDimensionMap();
        List<String> seen = new ArrayList<>();
        for (Map.Entry<String, Double> e : AD_ASTRA.entrySet()) {
            ServerLevel level = server.getLevel(key(e.getKey()));
            if (level == null) {
                problem(p, "ad_astra:" + e.getKey() + " isn't loaded");
                continue;
            }
            boolean pack = e.getKey().equals(PACK_DIMENSION);
            double wantY = pack ? PACK_GRAVITY_Y : -10.0 * e.getValue() / 9.807 + 0.0; // + 0: no -0.0 in the log
            double fraction = GravitySources.adAstraDimensionFraction(level.dimension());
            check(p, Math.abs(fraction - e.getValue() / 9.807) < 1.0E-5, e.getKey() + ": Ad Astra's fraction " + fraction);
            DimensionParametersResolver.Parameters listed = table.get(VsTyped.dimensionId(level));
            if (listed == null) {
                problem(p, e.getKey() + ": not in VS's table");
            } else {
                check(p, pack ? listed.getPriority() == 0 : listed.getPriority() == AdAstraShipGravity.PRIORITY,
                        e.getKey() + ": priority " + listed.getPriority());
                check(p, Math.abs(listed.getGravity().y() - wantY) < 1.0E-4 && listed.getGravity().x() == 0.0
                        && listed.getGravity().z() == 0.0, e.getKey() + ": VS's table has " + listed.getGravity());
                check(p, listed.getSeaLevel() == 62.0 && listed.getMaxY() == 962.0,
                        e.getKey() + ": sea level " + listed.getSeaLevel() + ", air to " + listed.getMaxY());
            }
            check(p, near(Ships.dimensionGravity(level), wantY), e.getKey() + ": Ships.dimensionGravity " + Ships.dimensionGravity(level));
            check(p, near(Ships.shipGravity(level), wantY), e.getKey() + ": Ships.shipGravity " + Ships.shipGravity(level));
            seen.add(e.getKey() + " " + fmt(wantY));
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().getNamespace().equals("ad_astra")) continue;
            // VS's own entries (overworld, nether, end), left alone: Ad Astra's Earth is the overworld at 1 g
            DimensionParametersResolver.Parameters listed = table.get(VsTyped.dimensionId(level));
            check(p, listed != null && listed.getPriority() == -1 && listed.getGravity().y() == -10.0,
                    level.dimension().location() + ": VS's own entry changed: " + (listed == null ? null : listed.getGravity()));
            check(p, near(Ships.dimensionGravity(level), -10.0), level.dimension().location() + ": " + Ships.dimensionGravity(level));
        }
        LOGGER.info("[Camafy/test] VS's table {}: {}", when, String.join(", ", seen));
        return p.toString();
    }

    /** One small ship, held static until every ship is ready, then dropped. */
    private static final class Drop {
        final ServerLevel level;
        final String name;
        final ServerShip ship;
        final ShipRef ref;
        final FakePlayer watcher;
        final ChunkPos home;
        final long builtAt;
        long releasedAt;
        long sampledAfter;
        double startY;
        double endY;
        Vec3 velocity = Vec3.ZERO;
        @Nullable
        Vec3 gravity;

        private Drop(ServerLevel level, String name, ServerShip ship, FakePlayer watcher, ChunkPos home) {
            this.level = level;
            this.name = name;
            this.ship = ship;
            this.ref = ShipRef.of(level, ship.getId());
            this.watcher = watcher;
            this.home = home;
            this.builtAt = level.getServer().getTickCount();
        }

        /** Eight iron blocks at {@code base}, assembled into a static ship, with a fake player beside it so VS loads it. */
        static Drop build(GameTestHelper helper, ServerLevel level, BlockPos base, String name, List<Drop> into) {
            ChunkPos home = new ChunkPos(base);
            level.setChunkForced(home.x, home.z, true);
            Set<BlockPos> blocks = new LinkedHashSet<>();
            for (int dx = 0; dx < 2; dx++) {
                for (int dy = 0; dy < 2; dy++) {
                    for (int dz = 0; dz < 2; dz++) {
                        BlockPos pos = base.offset(dx, dy, dz);
                        level.setBlock(pos, Blocks.IRON_BLOCK.defaultBlockState(), 3);
                        blocks.add(pos.immutable());
                    }
                }
            }
            FakePlayer watcher = FakePlayerFactory.get(level, new GameProfile(
                    UUID.nameUUIDFromBytes(("camafy-ship-gravity-" + name).getBytes(StandardCharsets.UTF_8)), "[Camafy test " + name + "]"));
            watcher.setPos(base.getX() + 0.5, base.getY() + 8.0, base.getZ() + 0.5);
            List<ServerPlayer> players = playerList(level);
            if (!players.contains(watcher)) players.add(watcher);
            ServerShip ship = ShipAssembler.assembleToShip(level, blocks, 1.0);
            if (ship == null) {
                players.remove(watcher);
                helper.fail("VS couldn't assemble a ship in " + name);
            }
            ship.setStatic(true);
            ChunkClaim claim = ship.getChunkClaim();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setChunkForced(claim.getXMiddle() + dx, claim.getZMiddle() + dz, true);
                }
            }
            Drop drop = new Drop(level, name, ship, watcher, home);
            into.add(drop);
            return drop;
        }

        void demandReady(GameTestHelper helper) {
            helper.assertTrue(ref.isLoaded() && Double.isFinite(ref.mass()) && ref.position() != null,
                    "VS hasn't loaded the " + name + " ship yet");
            helper.assertTrue(level.getServer().getTickCount() - builtAt >= 40, "letting the " + name + " chunks settle");
        }

        void release() {
            startY = ref.position().y;
            releasedAt = level.getServer().getTickCount();
            ship.setStatic(false);
        }

        void sample() {
            sampledAfter = level.getServer().getTickCount() - releasedAt;
            endY = ref.position().y;
            velocity = ref.velocity();
            gravity = ref.gravity();
        }

        double fell() {
            return startY - endY;
        }

        void cleanup() {
            playerList(level).remove(watcher);
            ship.setStatic(true);
        }
    }

    /** The server's own player list (what VS reads), not the read-only view {@code getPlayers()} hands out. */
    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> playerList(ServerLevel level) {
        try {
            return (List<ServerPlayer>) ObfuscationReflectionHelper.findField(PlayerList.class, "f_11196_")
                    .get(level.getServer().getPlayerList());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("can't reach the server's player list", e);
        }
    }

    private static ResourceKey<Level> key(String path) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("ad_astra", path));
    }

    private static boolean near(@Nullable Vec3 g, double y) {
        return g != null && Math.abs(g.x) < 1.0E-6 && Math.abs(g.z) < 1.0E-6 && Math.abs(g.y - y) < 1.0E-3;
    }

    private static void check(StringBuilder problems, boolean ok, String what) {
        if (!ok) problem(problems, what);
    }

    private static void problem(StringBuilder problems, String what) {
        problems.append(problems.length() > 0 ? "; " : "").append(what);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }
}
