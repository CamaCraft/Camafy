package net.camacraft.camafy.gametest.vs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.PhysBody;
import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipForces;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.core.api.ships.properties.ChunkClaim;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bodies riding Valkyrien Skies ships, the rules of 0.1.43 (the owner's reports of 2026-10-18), with real VS rafts:
 * a body a turning ship lets go of keeps the ship's turn while it flies ({@code shipCarryKeepsTheSpin}), and a mob
 * walking on a ship that stands at no whole world height doesn't jump every few ticks ({@code decksDontMakeMobsJump}).
 * Each rule is also run with its switch off, to show what it changes. One batch per test: the switches are global.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ShipRiderGameTests {
    private static final String FLOOR = "weather_floor";
    private static final int TIMEOUT = 1200;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** The jumps of every living body, by id (a Forge listener, registered once). */
    private static final Map<UUID, Integer> JUMPS = new ConcurrentHashMap<>();
    /** The spin hook: a ship held level at a point and turned about world y (the pack harness's ShipDriver, cut down). */
    private static final Map<Long, Spin> SPIN = new ConcurrentHashMap<>();

    private record Spin(Vec3 hold, double omega, Vec3 gravity) {}

    static {
        MinecraftForge.EVENT_BUS.addListener((LivingEvent.LivingJumpEvent e) -> JUMPS.merge(e.getEntity().getUUID(), 1, Integer::sum));
        if (Ships.available()) ShipForces.registerHook(new ResourceLocation(Camafy.MODID, "test_spin"), ShipRiderGameTests::spinStep);
    }

    private static void spinStep(PhysBody ship, double dt) {
        Spin t = SPIN.get(ship.id());
        if (t == null || ship.isStatic()) return;
        double m = ship.mass();
        if (!(m > 0.0) || !Double.isFinite(m)) return;
        Vector3d p = ship.position(new Vector3d());
        Vector3d v = ship.velocity(new Vector3d());
        double k = 6.0;
        double tx = (t.hold.x - p.x) * 2.0, ty = (t.hold.y - p.y) * 2.0, tz = (t.hold.z - p.z) * 2.0;
        ship.applyForce(new Vector3d(-t.gravity.x + (tx - v.x) * k, -t.gravity.y + (ty - v.y) * k, -t.gravity.z + (tz - v.z) * k).mul(m));
        Vector3d w = ship.angularVelocity(new Vector3d());
        Vector3d up = ship.dirToWorld(new Vector3d(0.0, 1.0, 0.0));
        Vector3d level = new Vector3d(up).cross(0.0, 1.0, 0.0);
        double kw = 12.0;
        double ax = clamp((level.x * 8.0 - w.x) * kw, 40.0);
        double ay = clamp((t.omega - w.y) * kw, 3.0);
        double az = clamp((level.z * 8.0 - w.z) * kw, 40.0);
        double ix = ship.inertiaAbout(new Vector3d(1.0, 0.0, 0.0));
        double iy = ship.inertiaAbout(new Vector3d(0.0, 1.0, 0.0));
        double iz = ship.inertiaAbout(new Vector3d(0.0, 0.0, 1.0));
        if (!Double.isFinite(ix) || !Double.isFinite(iy) || !Double.isFinite(iz)) return;
        ship.applyTorque(new Vector3d(ax * ix, ay * iy, az * iz));
    }

    private static double clamp(double value, double limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    // ---- a body let go of keeps the ship's turn --------------------------------------------------------------------

    /** A pig on a raft turning at 1 rad/s is shoved off its edge: in the air it goes on turning at the raft's rate. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_spin", timeoutTicks = TIMEOUT)
    public static void aBodyATurningShipLetsGoOfKeepsItsTurn(GameTestHelper helper) {
        spinTest(helper, 0, false);
    }

    /** The same with {@code shipCarryKeepsTheSpin} off: the pig stops turning the moment the raft lets go of it. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_spin_off", timeoutTicks = TIMEOUT)
    public static void withTheSpinOffABodyLetGoOfStopsTurning(GameTestHelper helper) {
        spinTest(helper, 1, true);
    }

    private static void spinTest(GameTestHelper helper, int index, boolean spinOff) {
        Rig rig = Rig.open(helper, index);
        if (rig == null) return;
        Raft raft = rig.raft(7, 7);
        if (raft == null) return;
        ShipCarry.forceSpinOff(spinOff);
        ShipCarry.forceOff(false);
        Pig[] pig = new Pig[1];
        List<double[]> rows = new ArrayList<>(); // yaw, carried, onGround
        double[] deckRate = {Double.NaN};
        GameTestSequence seq = helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    // two blocks east of the raft's middle (its edge a block and a half further), facing north; with its AI on
                    // (a mob without AI never moves, so it never falls onto the deck) but no goals and no speed of its own
                    Pig p = rig.pigOn(raft, raft.corner.offset(5, 0, 3));
                    p.goalSelector.removeAllGoals(g -> true);
                    p.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
                    p.setNoAi(false);
                    pig[0] = p;
                    raft.spin(1.0);
                })
                .thenWaitUntil(() -> {
                    Vec3 w = raft.ref.angularVelocity();
                    helper.assertTrue(w != null && w.y >= 0.9, "the raft isn't turning yet: " + w);
                })
                .thenIdle(20)
                .thenWaitUntil(() -> {
                    Pig p = pig[0];
                    if (!ShipEntities.isCarried(p) && p.tickCount % 20 == 0) {
                        LOGGER.info("[camafy rider test] not carried yet: pig at {} (on ground {}, ticks since ship {}), raft at {} spinning {}, underfoot {}, stands rejected {}",
                                p.position(), p.onGround(), ShipEntities.ticksSinceShip(p), raft.ref.position(), raft.ref.angularVelocity(),
                                raft.ref.isUnderfoot(p), ShipCarry.rejectedStands());
                    }
                    helper.assertTrue(ShipEntities.isCarried(p), "VS isn't carrying the pig on the turning raft");
                })
                .thenExecute(rows::clear);
        for (int i = 0; i < 10; i++) {
            seq = seq.thenExecuteAfter(1, () -> rows.add(row(pig[0])));
        }
        seq = seq.thenExecute(() -> {
                    deckRate[0] = meanRate(rows, 0, rows.size());
                    LOGGER.info("[camafy rider test] carried: the pig turns {} deg a tick (raft {} rad/s)", fmt(deckRate[0]),
                            fmt(raft.ref.angularVelocity().y));
                    // (the gametest server ticks as fast as it can while VS's physics keeps its own pace: a tick turns the raft
                    // by far less than a twentieth of its turn a second)
                    helper.assertTrue(Math.abs(deckRate[0]) > 0.1, "the raft's turn doesn't reach the pig: " + fmt(deckRate[0]) + " deg a tick");
                    // shoved outward and up: off the edge in a tick or two
                    Vec3 out = pig[0].position().subtract(raft.ref.position());
                    Vec3 dir = new Vec3(out.x, 0.0, out.z).normalize();
                    pig[0].setDeltaMovement(dir.scale(0.7).add(0.0, 0.45, 0.0));
                    pig[0].hasImpulse = true;
                    rows.clear();
                });
        for (int i = 0; i < 24; i++) {
            seq = seq.thenExecuteAfter(1, () -> rows.add(row(pig[0])));
        }
        seq.thenExecute(() -> {
            // the ticks after the raft let go, while the pig is in the air
            int first = -1, last = -1;
            for (int i = 1; i < rows.size(); i++) {
                double[] r = rows.get(i);
                if (first < 0 && r[1] == 0.0 && r[2] == 0.0) first = i;
                if (first >= 0 && (r[2] != 0.0 || r[1] != 0.0)) {
                    last = i;
                    break;
                }
            }
            if (last < 0) last = rows.size();
            StringBuilder trace = new StringBuilder();
            for (double[] r : rows) trace.append(String.format(java.util.Locale.ROOT, " %.1f%s%s", r[0], r[1] != 0.0 ? "c" : "", r[2] != 0.0 ? "g" : ""));
            LOGGER.info("[camafy rider test] after the shove (yaw, c carried, g on ground):{}", trace);
            helper.assertTrue(first >= 0, "the raft never let go of the pig in the air: " + trace);
            int airborne = last - first;
            helper.assertTrue(airborne >= 5, "only " + airborne + " airborne ticks after the release: " + trace);
            double airRate = meanRate(rows, first, last);
            LOGGER.info("[camafy rider test] released: {} airborne ticks, turning {} deg a tick (on the deck {}), spin {}",
                    airborne, fmt(airRate), fmt(deckRate[0]), spinOff ? "off" : "on");
            if (spinOff) {
                helper.assertTrue(Math.abs(airRate) < 0.1 * Math.abs(deckRate[0]) + 0.01, "with the spin off the pig still turns " + fmt(airRate) + " deg a tick in the air");
            } else {
                helper.assertTrue(Math.signum(airRate) == Math.signum(deckRate[0]) && Math.abs(airRate - deckRate[0]) <= 0.5 * Math.abs(deckRate[0]),
                        "in the air the pig turns " + fmt(airRate) + " deg a tick, on the deck it turned " + fmt(deckRate[0]));
            }
            raft.stop();
            if (pig[0] != null) pig[0].discard();
            rig.close();
            ShipCarry.forceSpinOff(false);
            helper.succeed();
        });
    }

    private static double[] row(Pig pig) {
        return new double[]{pig.getYRot(), ShipEntities.isCarried(pig) ? 1.0 : 0.0, pig.onGround() ? 1.0 : 0.0};
    }

    /** The mean yaw change a tick over rows {@code from} to {@code to} (exclusive), wrapped. */
    private static double meanRate(List<double[]> rows, int from, int to) {
        if (to - from < 2) return 0.0;
        double sum = 0.0;
        for (int i = from + 1; i < to; i++) sum += Mth.wrapDegrees(rows.get(i)[0] - rows.get(i - 1)[0]);
        return sum / (to - from - 1);
    }

    // ---- a mob walking on a ship doesn't jump ----------------------------------------------------------------------

    /** A pig with its AI walks the length of a raft standing 0.3 blocks above whole heights over a floor: no jumps. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_walk", timeoutTicks = TIMEOUT)
    public static void aMobWalkingAlongARaftDoesntJump(GameTestHelper helper) {
        walkTest(helper, 2, false);
    }

    /** The same with {@code decksDontMakeMobsJump} off: VS 2.4.11 alone has it jump every few ticks. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_walk_off", timeoutTicks = TIMEOUT)
    public static void withTheRuleOffAMobWalkingAlongARaftJumpsAgainAndAgain(GameTestHelper helper) {
        walkTest(helper, 3, true);
    }

    private static void walkTest(GameTestHelper helper, int index, boolean ruleOff) {
        Rig rig = Rig.open(helper, index);
        if (rig == null) return;
        ServerLevel level = rig.level;
        // a stone floor under where the raft will stand, its top at base.y + 1
        BlockPos floor = rig.base.offset(0, 0, 10);
        for (int dx = -2; dx <= 20; dx++) {
            for (int dz = -3; dz <= 3; dz++) level.setBlock(floor.offset(dx, 0, dz), Blocks.STONE.defaultBlockState(), 3);
        }
        Raft raft = rig.raft(15, 3);
        if (raft == null) return;
        ShipCarry.forceMobJumpOff(ruleOff);
        Pig[] pig = new Pig[1];
        double[] startX = {0.0};
        int[] refusedBefore = {0};
        GameTestSequence seq = helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    // the raft's corner block centred 1.8 above the floor top: its deck top at floor + 2.3, a world height no
                    // whole number reaches (the owner's ships, moved or turned, are never at whole heights either)
                    raft.put(new Vector3d(floor.getX() + 0.5, floor.getY() + 1.8, floor.getZ() + 0.5));
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Pig p = rig.pigOn(raft, raft.corner.offset(1, 0, 1));
                    p.setNoAi(false);
                    pig[0] = p;
                    JUMPS.remove(p.getUUID());
                    startX[0] = p.getX();
                    refusedBefore[0] = ShipCarry.deckJumpsRefused();
                    ShipCarry.debugDeckJumps = true;
                });
        // every ten ticks, the pig is sent to the floor under the raft's far end (vanilla's path runs along the floor,
        // the pig walks the deck above it)
        int[] seen = {0};
        for (int i = 0; i < 100; i++) {
            final int tick = i;
            seq = seq.thenExecuteAfter(1, () -> {
                Pig p = pig[0];
                if (tick % 10 == 0) p.getNavigation().moveTo(floor.getX() + 13.5, floor.getY() + 1.0, floor.getZ() + 0.5, 1.0);
                int jumps = JUMPS.getOrDefault(p.getUUID(), 0);
                if (jumps != seen[0] || tick % 10 == 0) {
                    LOGGER.info("[camafy rider test] t{} pig at {} on ground {} carried {} path {} jumps {} refused {}", tick,
                            String.format(java.util.Locale.ROOT, "%.2f %.3f %.2f", p.getX(), p.getY(), p.getZ()), p.onGround(),
                            ShipEntities.isCarried(p), p.getNavigation().getPath() == null ? "none" : p.getNavigation().getPath().getNextNodeIndex()
                                    + "/" + p.getNavigation().getPath().getNodeCount(), jumps, ShipCarry.deckJumpsRefused() - refusedBefore[0]);
                    seen[0] = jumps;
                }
            });
        }
        seq.thenExecuteAfter(1, () -> {
            ShipCarry.debugDeckJumps = false;
            Pig p = pig[0];
            int jumps = JUMPS.getOrDefault(p.getUUID(), 0);
            double walked = p.getX() - startX[0];
            int refused = ShipCarry.deckJumpsRefused() - refusedBefore[0];
            LOGGER.info("[camafy rider test] the pig walked {} blocks east along the raft, jumped {} times, {} jumps refused, rule {}",
                    fmt(walked), jumps, refused, ruleOff ? "off" : "on");
            helper.assertTrue(walked >= (ruleOff ? 0.3 : 2.0), "the pig didn't walk along the raft (moved " + fmt(walked) + " blocks east, " + jumps + " jumps)");
            if (ruleOff) {
                helper.assertTrue(jumps >= 3, "with the rule off VS alone had the pig jump only " + jumps + " times");
            } else {
                helper.assertTrue(jumps <= 1, "the pig jumped " + jumps + " times walking along the raft (" + refused + " refused)");
                helper.assertTrue(refused >= 3, "the rule refused only " + refused + " jumps");
            }
            if (pig[0] != null) pig[0].discard();
            rig.close();
            ShipCarry.forceMobJumpOff(false);
            helper.succeed();
        });
    }

    private static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.2f", v);
    }

    // ---- rigs ------------------------------------------------------------------------------------------------------

    /** A place far from every test plot, its chunks kept loaded, with a watching fake player (what VS loads ships for). */
    private static final class Rig {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos base;
        final FakePlayer watcher;

        private Rig(GameTestHelper helper, BlockPos base, FakePlayer watcher) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.base = base;
            this.watcher = watcher;
        }

        @Nullable
        static Rig open(GameTestHelper helper, int index) {
            if (!Ships.available()) {
                LOGGER.warn("[camafy rider test] no Valkyrien Skies on this runtime: nothing to ride");
                helper.succeed();
                return null;
            }
            ServerLevel level = helper.getLevel();
            int x = 3000 + 96 * index;
            int z = 3800;
            for (int cx = (x - 16) >> 4; cx <= (x + 40) >> 4; cx++) {
                for (int cz = (z - 16) >> 4; cz <= (z + 40) >> 4; cz++) level.setChunkForced(cx, cz, true);
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            FakePlayer watcher = FakePlayerFactory.get(level, new GameProfile(
                    UUID.nameUUIDFromBytes(("camafy-ship-rider-" + index).getBytes(StandardCharsets.UTF_8)), "[Camafy ship rider " + index + "]"));
            watcher.setPos(x + 4.5, y + 10.0, z + 6.5);
            List<ServerPlayer> players = playerList(level);
            if (!players.contains(watcher)) players.add(watcher);
            return new Rig(helper, new BlockPos(x, y, z), watcher);
        }

        /** A flat oak raft {@code length} along x by {@code width} along z, built in the air beside the rig, pinned. */
        @Nullable
        Raft raft(int length, int width) {
            BlockPos at = base.offset(2, 8, 16);
            Set<BlockPos> blocks = new LinkedHashSet<>();
            for (int dx = 0; dx < length; dx++) {
                for (int dz = 0; dz < width; dz++) {
                    BlockPos pos = at.offset(dx, 0, dz);
                    level.setBlock(pos, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                    blocks.add(pos.immutable());
                }
            }
            ServerShip ship = ShipAssembler.assembleToShip(level, blocks, 1.0);
            if (ship == null) {
                helper.fail("VS couldn't assemble the raft");
                return null;
            }
            ship.setStatic(true);
            ChunkClaim claim = ship.getChunkClaim();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) level.setChunkForced(claim.getXMiddle() + dx, claim.getZMiddle() + dz, true);
            }
            return new Raft(this, ship);
        }

        /** A pig that can't die, standing on one of the raft's blocks, with no AI (give it back with setNoAi(false)). */
        Pig pigOn(Raft raft, BlockPos shipBlock) {
            Vec3 top = raft.ref.toWorld(new Vec3(shipBlock.getX() + 0.5, shipBlock.getY() + 1.0, shipBlock.getZ() + 0.5));
            Pig pig = EntityType.PIG.create(level);
            pig.setNoAi(true);
            pig.setPersistenceRequired();
            pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
            pig.setHealth(1000.0F);
            pig.moveTo(top.x, top.y + 0.02, top.z, 0.0F, 0.0F);
            level.addFreshEntity(pig);
            return pig;
        }

        void close() {
            playerList(level).remove(watcher);
        }
    }

    /** A pinned flat raft, moved by VS's teleport or turned by the spin hook. */
    private static final class Raft {
        final Rig rig;
        final ServerShip ship;
        final ShipRef ref;
        /** The raft's block with the lowest x, then z (shipyard). */
        @Nullable
        BlockPos corner;

        Raft(Rig rig, ServerShip ship) {
            this.rig = rig;
            this.ship = ship;
            this.ref = ShipRef.of(rig.level, ship.getId());
        }

        /** Game-test condition: VS has loaded the raft with its blocks. */
        void demandReady() {
            rig.helper.assertTrue(ref.isLoaded(), "VS hasn't loaded raft " + ship.getId() + " yet");
            if (corner == null) {
                BlockPos[] found = {null};
                ref.forEachBlock(state -> state.is(Blocks.OAK_PLANKS), (pos, state) -> {
                    BlockPos c = found[0];
                    if (c == null || pos.getX() < c.getX() || pos.getX() == c.getX() && pos.getZ() < c.getZ()) found[0] = pos.immutable();
                });
                corner = found[0];
            }
            rig.helper.assertTrue(corner != null, "raft " + ship.getId() + " has no planks yet");
        }

        /** Moves the raft so its corner block's centre is at {@code centre} in the world. */
        void put(Vector3d centre) {
            if (corner == null) throw new IllegalStateException("the raft isn't ready");
            ShipTransform transform = ship.getTransform();
            Vector3d offset = new Vector3d(corner.getX() + 0.5, corner.getY() + 0.5, corner.getZ() + 0.5).sub(transform.getPositionInShip());
            Quaterniond rotation = new Quaterniond(transform.getShipToWorldRotation());
            rotation.transform(offset);
            teleport(ship, new Vector3d(centre).sub(offset), rotation);
        }

        /** Lets the raft go and turns it about world y at {@code omega} rad/s, held level where it is. */
        void spin(double omega) {
            Vec3 g = ref.gravity();
            if (g == null) g = Ships.dimensionGravity(rig.level);
            SPIN.put(ship.getId(), new Spin(ref.position(), omega, g == null ? Vec3.ZERO : g));
            ship.setStatic(false);
        }

        void stop() {
            SPIN.remove(ship.getId());
            ship.setStatic(true);
        }
    }

    /** VS's own ship teleport (by reflection: its teleport data lives in VS's internal classes, with Kotlin default arguments). */
    private static void teleport(ServerShip ship, Vector3d position, Quaterniond rotation) {
        try {
            Class<?> dataClass = Class.forName("org.valkyrienskies.core.impl.game.ShipTeleportDataImpl");
            Class<?> marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker");
            java.lang.reflect.Constructor<?> ctor = dataClass.getConstructor(org.joml.Vector3dc.class, org.joml.Quaterniondc.class,
                    org.joml.Vector3dc.class, org.joml.Vector3dc.class, String.class, Double.class, org.joml.Vector3dc.class, int.class, marker);
            Object data = ctor.newInstance(position, rotation, new Vector3d(), new Vector3d(), ship.getChunkClaimDimension(), 1.0, null,
                    1 << 6, null);
            Object world = org.valkyrienskies.mod.api.ValkyrienSkies.api().getServerShipWorld(
                    net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer());
            for (java.lang.reflect.Method m : world.getClass().getMethods()) {
                if (m.getName().equals("teleportShip") && m.getParameterCount() == 2) {
                    m.invoke(world, ship, data);
                    return;
                }
            }
            throw new IllegalStateException("VS's ship world has no teleportShip");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("can't move the raft: " + e, e);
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
}
