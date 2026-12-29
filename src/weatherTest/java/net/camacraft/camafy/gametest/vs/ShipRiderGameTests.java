package net.camacraft.camafy.gametest.vs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.PhysBody;
import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipForces;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.compat.vs.impl.ShipCarryVs;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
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
import org.valkyrienskies.core.internal.world.VsiPlayer;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;
import org.valkyrienskies.mod.common.networking.PacketPlayerShipMotion;
import org.valkyrienskies.mod.common.networking.VSGamePackets;
import org.valkyrienskies.mod.common.util.EntityDragger;
import org.valkyrienskies.mod.common.util.EntityDraggingInformation;
import org.valkyrienskies.mod.mixinducks.world.entity.PlayerDuck;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bodies riding Valkyrien Skies ships, the rules of 0.1.43, with real VS rafts:
 * a body a turning ship lets go of keeps the ship's turn while it flies ({@code shipCarryKeepsTheSpin}), a mob
 * walking on a ship that stands at no whole world height doesn't jump every few ticks ({@code decksDontMakeMobsJump}), and
 * a walk on a turning ship goes where the walker looks ({@code carriedStepsTurnWithTheDeck}). And bodies that touch each
 * other aboard don't throw each other off ({@code ShipCarry.bodiesAboardHoldEachOther}, 0.1.170).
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
    /** The spin hook: a ship held level at a point and turned about world y. */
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
        // (long enough for some twenty of the physics' frames: only every third tick or so of this server has one)
        for (int i = 0; i < 60; i++) {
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
                // let go of in a tick without a frame of the physics, in which the raft stood still: a tick of its velocity there
                Vec3 beside = raft.ref.position().add(6.0, 1.0, 0.0), deck = raft.ref.velocityAt(beside);
                org.joml.Vector3dc kept = letGo(pig[0], raft, beside, 0.0).getAddedMovementLastTick();
                helper.assertTrue(deck != null && deck.length() > 3.0 && new Vec3(kept.x(), kept.y(), kept.z()).distanceTo(deck.scale(0.05)) < 1.0e-3,
                        "let go of in a tick in which the raft stood still, the pig keeps " + kept + " blocks a tick of its " + deck + " m/s");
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
                    // whole number reaches (a moved or turned ship is never at whole heights either)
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
        // every ten ticks, and whenever it stands there without a path (in the air it gets none), the pig is sent to the
        // floor under the raft's far end (vanilla's path runs along the floor, the pig walks the deck above it)
        int[] seen = {0};
        for (int i = 0; i < 100; i++) {
            final int tick = i;
            seq = seq.thenExecuteAfter(1, () -> {
                Pig p = pig[0];
                if (tick % 10 == 0 || p.onGround() && p.getNavigation().isDone()) p.getNavigation().moveTo(floor.getX() + 13.5, floor.getY() + 1.0, floor.getZ() + 0.5, 1.0);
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

    // ---- a walk on a turning ship goes where the walker looks -------------------------------------------------------

    /** A pig walks straight on over a raft turning at 2 rad/s: its speed points where it looks at every step. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_heading", timeoutTicks = TIMEOUT)
    public static void aWalkOnATurningShipGoesWhereTheWalkerLooks(GameTestHelper helper) {
        headingTest(helper, 4, false);
    }

    /** The same with {@code carriedStepsTurnWithTheDeck} off: the speed left from each step stays behind the look. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_heading_off", timeoutTicks = TIMEOUT)
    public static void withTheStepTurnOffAWalkOnATurningShipFallsBehindTheLook(GameTestHelper helper) {
        headingTest(helper, 5, true);
    }

    /** The walk, and then a jump with no more input: in the air the pig's speed keeps its heading in the world either way. */
    private static void headingTest(GameTestHelper helper, int index, boolean ruleOff) {
        Rig rig = Rig.open(helper, index);
        if (rig == null) return;
        Raft raft = rig.raft(9, 9);
        if (raft == null) return;
        ShipCarry.forceStepTurnOff(ruleOff);
        Walker[] pig = new Walker[1];
        double[] lastYaw = {0.0};
        double[] walk = {0.0, 0.0}; // how far the look has turned, the most the walk was off it
        List<double[]> air = new ArrayList<>(); // look, heading
        int[] steps = {0};
        helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    // a block in from the raft's west edge, looking along it to the east
                    Walker p = rig.stand(new Walker(rig.level), raft, raft.corner.offset(1, 0, 4));
                    p.goalSelector.removeAllGoals(g -> true);
                    p.setYRot(-90.0F);
                    p.setYHeadRot(-90.0F);
                    p.setYBodyRot(-90.0F);
                    p.setNoAi(false);
                    pig[0] = p;
                    raft.spin(2.0);
                })
                .thenWaitUntil(() -> {
                    Vec3 w = raft.ref.angularVelocity();
                    helper.assertTrue(w != null && w.y >= 1.8, "the raft isn't turning yet: " + w);
                    helper.assertTrue(pig[0].onGround() && ShipEntities.isCarried(pig[0]), "VS isn't carrying the pig on the turning raft");
                })
                .thenExecute(() -> {
                    pig[0].walking = true;
                    lastYaw[0] = pig[0].getYRot();
                })
                .thenIdle(3)
                // looked at once a tick, until the raft has turned far enough
                .thenWaitUntil(() -> {
                    Walker p = pig[0];
                    Vec3 v = p.getDeltaMovement();
                    helper.assertTrue(p.onGround() && ShipEntities.isCarried(p), "the pig isn't walking on the raft: " + p.position());
                    walk[0] += Math.abs(Mth.wrapDegrees(p.getYRot() - lastYaw[0]));
                    lastYaw[0] = p.getYRot();
                    walk[1] = Math.max(walk[1], Math.abs(Mth.wrapDegrees(heading(v) - p.getYRot())));
                    steps[0]++;
                    helper.assertTrue(walk[0] >= 25.0 && steps[0] >= 15, "still walking: the raft has turned " + fmt(walk[0]) + " degrees");
                })
                .thenExecute(() -> {
                    Walker p = pig[0];
                    p.walking = false;
                    p.setDeltaMovement(p.getDeltaMovement().multiply(1.0, 0.0, 1.0).add(0.0, 0.42, 0.0));
                    p.hasImpulse = true;
                })
                .thenIdle(1)
                .thenWaitUntil(() -> {
                    Walker p = pig[0];
                    if (!p.onGround()) air.add(new double[]{p.getYRot(), heading(p.getDeltaMovement())});
                    helper.assertTrue(p.onGround() && !air.isEmpty(), "still in the air");
                })
                .thenExecute(() -> {
                    double airTurn = 0.0, airOff = 0.0;
                    for (double[] r : air) {
                        airTurn = Math.max(airTurn, Math.abs(Mth.wrapDegrees(r[0] - air.get(0)[0])));
                        airOff = Math.max(airOff, Math.abs(Mth.wrapDegrees(r[1] - air.get(0)[1])));
                    }
                    LOGGER.info("[camafy rider test] walked {} steps while the raft turned {} degrees: at most {} degrees off the look, rule {}; {} ticks in the air: the look turned {}, the heading {} degrees",
                            steps[0], fmt(walk[0]), fmt(walk[1]), ruleOff ? "off" : "on", air.size(), fmt(airTurn), fmt(airOff));
                    if (ruleOff) {
                        helper.assertTrue(walk[1] >= 0.5, "with the rule off the walk was only " + fmt(walk[1]) + " degrees off the look");
                    } else {
                        helper.assertTrue(walk[1] <= 0.1, "the walk went up to " + fmt(walk[1]) + " degrees off the look");
                    }
                    helper.assertTrue(air.size() >= 5, "the pig was in the air for only " + air.size() + " ticks");
                    helper.assertTrue(airOff <= 0.05, "in the air the pig's heading turned by " + fmt(airOff) + " degrees");
                    raft.stop();
                    pig[0].discard();
                    rig.close();
                    ShipCarry.forceStepTurnOff(false);
                    helper.succeed();
                });
    }

    /** The yaw a horizontal speed points to. */
    private static double heading(Vec3 v) {
        return Math.toDegrees(Math.atan2(-v.x, v.z));
    }

    /** A pig that walks straight on to where it looks, slowly, while told to. */
    private static final class Walker extends Pig {
        boolean walking;
        private Vec3 left = Vec3.ZERO;

        Walker(ServerLevel level) {
            super(EntityType.PIG, level);
        }

        @Override
        public void tick() {
            left = getDeltaMovement();
            super.tick();
        }

        @Override
        public void travel(Vec3 input) {
            // vanilla drops the parts of a speed below 0.003 a tick just before this, which would turn so slow a walk
            setDeltaMovement(left.x, getDeltaMovement().y, left.z);
            setSpeed(0.01F);
            super.travel(walking ? new Vec3(0.0, 0.0, 1.0) : Vec3.ZERO);
        }
    }

    // ---- bodies that touch each other ------------------------------------------------------------------------------

    /** A pig got out of a boat on a raft and stands on it: both are carried, and both keep their spot while the raft turns. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_boat", timeoutTicks = 24000)
    public static void aPigOnABoatAboardGoesWithTheShip(GameTestHelper helper) {
        boatTest(helper, 6, false);
    }

    /** The same with the rule off: VS takes the boat for the world's ground and lets go of the pig. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_boat_off", timeoutTicks = 24000)
    public static void withTheRuleOffAPigOnABoatIsLetGoOf(GameTestHelper helper) {
        boatTest(helper, 7, true);
    }

    private static void boatTest(GameTestHelper helper, int index, boolean ruleOff) {
        Rig rig = Rig.open(helper, index);
        if (rig == null) return;
        Raft raft = rig.raft(7, 7);
        if (raft == null) return;
        ShipCarry.forceBodiesOff(ruleOff);
        Boat[] boat = new Boat[1];
        Pig[] pig = new Pig[1];
        int[] carried = new int[2];
        Vec3[] spot = new Vec3[2];
        long[] until = new long[1];
        GameTestSequence seq = helper.startSequence()
                .thenWaitUntil(raft::demandReady)
                .thenExecute(() -> {
                    Vec3 top = raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(5, 1, 3)));
                    boat[0] = new Boat(rig.level, top.x, top.y + 0.02, top.z);
                    rig.level.addFreshEntity(boat[0]);
                })
                .thenWaitUntil(() -> helper.assertTrue(boat[0].onGround() && ShipEntities.isCarried(boat[0]), "the boat doesn't stand on the raft yet"))
                .thenExecute(() -> {
                    Pig p = rig.pigOn(raft, raft.corner.offset(5, 0, 3));
                    p.goalSelector.removeAllGoals(g -> true);
                    p.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
                    // as the game sets down who gets out of a boat on a deck: on top of it, from the ship on (stepOff)
                    p.moveTo(boat[0].getX(), boat[0].getBoundingBox().maxY + 0.05, boat[0].getZ(), 0.0F, 0.0F);
                    p.setNoAi(false);
                    ShipEntities.stepOff(p, raft.ref);
                    pig[0] = p;
                })
                .thenWaitUntil(() -> helper.assertTrue(pig[0].onGround(), "the pig hasn't landed on the boat yet"))
                .thenIdle(5);
        for (int i = 0; i < 20; i++) {
            seq = seq.thenExecuteAfter(1, () -> {
                if (ShipEntities.isCarried(boat[0])) carried[0]++;
                if (ShipEntities.isCarried(pig[0])) carried[1]++;
            });
        }
        seq = seq.thenExecute(() -> {
            LOGGER.info("[camafy rider test] of 20 ticks the raft carried the boat in {} and the pig on it in {}, rule {}", carried[0], carried[1],
                    ruleOff ? "off" : "on");
            if (ruleOff) helper.assertTrue(carried[1] < 5, "with the rule off VS alone carried the pig in " + carried[1] + " of 20 ticks");
            else helper.assertTrue(carried[0] == 20 && carried[1] == 20, "of 20 ticks the raft carried the boat in " + carried[0] + " and the pig in " + carried[1]);
        });
        if (!ruleOff) {
            seq = seq.thenExecute(() -> raft.spin(1.0))
                    .thenWaitUntil(() -> {
                        Vec3 w = raft.ref.angularVelocity();
                        helper.assertTrue(w != null && w.y >= 0.9, "the raft isn't turning yet: " + w);
                    })
                    .thenExecute(() -> {
                        spot[0] = raft.ref.toShip(boat[0].position());
                        spot[1] = raft.ref.toShip(pig[0].position());
                        until[0] = System.currentTimeMillis() + 1500L; // about a quarter turn: VS's physics keeps its own time
                    })
                    .thenWaitUntil(() -> helper.assertTrue(System.currentTimeMillis() >= until[0], "the raft is still turning"))
                    .thenExecute(() -> {
                        double b = raft.ref.toShip(boat[0].position()).subtract(spot[0]).horizontalDistance();
                        double p = raft.ref.toShip(pig[0].position()).subtract(spot[1]).horizontalDistance();
                        LOGGER.info("[camafy rider test] on the turning raft the boat strayed {} and the pig on it {}", fmt(b), fmt(p));
                        helper.assertTrue(b < 0.4 && p < 0.4, "the boat strayed " + fmt(b) + " blocks and the pig on it " + fmt(p));
                        raft.stop();
                    });
        }
        seq.thenExecute(() -> {
            pig[0].discard();
            boat[0].discard();
            rig.close();
            ShipCarry.forceBodiesOff(false);
            helper.succeed();
        });
    }

    // ---- a step down -------------------------------------------------------------------------------------------------

    /** A body that steps off a block of its ship, or off a boat aboard, is still on that ship. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_step", timeoutTicks = TIMEOUT)
    public static void aStepDownDoesntTakeABodyOffItsShip(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 34);
        if (rig == null) return;
        Raft raft = rig.raft(7, 7);
        if (raft == null) return;
        Boat[] boat = new Boat[1];
        helper.startSequence().thenWaitUntil(raft::demandReady).thenExecute(() -> {
            rig.level.setBlock(raft.corner.offset(1, 1, 3), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            Vec3 top = raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(4, 1, 3)));
            boat[0] = new Boat(rig.level, top.x, top.y + 0.02, top.z);
            rig.level.addFreshEntity(boat[0]);
        }).thenWaitUntil(() -> helper.assertTrue(boat[0].onGround() && ShipEntities.isCarried(boat[0]), "the boat doesn't stand on the raft yet")).thenExecute(() -> {
            Pig pig = rig.pigOn(raft, raft.corner.offset(1, 1, 3));
            Vec3 block = raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(1, 2, 3)));
            stepOff(helper, raft, pig, block, 0.5, "a block of the raft");
            double fell = stepOff(helper, raft, pig, new Vec3(boat[0].getX(), boat[0].getBoundingBox().maxY, boat[0].getZ()),
                    boat[0].getBbWidth() / 2.0, "a boat aboard");
            helper.assertTrue(fell < 0.01, "the boat didn't stop the way down of the step off it (" + fell + "): nothing was tested");
            pig.discard();
            boat[0].discard();
            rig.close();
        }).thenSucceed();
    }

    /** A boat aboard that rises by a hair, as it does while its ship starts or climbs, still holds up who stands on it. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_step", timeoutTicks = TIMEOUT)
    public static void aBoatThatRisesKeepsWhoStandsOnIt(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 35);
        if (rig == null) return;
        Raft raft = rig.raft(7, 7);
        if (raft == null) return;
        Boat[] boat = new Boat[1];
        helper.startSequence().thenWaitUntil(raft::demandReady).thenExecute(() -> {
            Vec3 deck = raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(3, 1, 3)));
            boat[0] = new Boat(rig.level, deck.x, deck.y + 0.02, deck.z);
            rig.level.addFreshEntity(boat[0]);
        }).thenWaitUntil(() -> helper.assertTrue(boat[0].onGround() && ShipEntities.isCarried(boat[0]), "the boat doesn't stand on the raft yet")).thenExecute(() -> {
            Pig pig = rig.pigOn(raft, raft.corner.offset(3, 1, 3));
            pig.setPos(boat[0].getX(), boat[0].getBoundingBox().maxY, boat[0].getZ());
            pig.setOldPosAndRot();
            ShipEntities.stepOff(pig, raft.ref);
            for (int i = 0; i < 3; i++) step(pig, 0.0);
            helper.assertTrue(pig.onGround() && isOn(pig, raft), "the pig doesn't stand on the boat but at " + pig.position());
            for (int i = 1; i <= 20; i++) {
                rise(boat[0], i % 3 == 0 ? -0.004 : 0.003);
                step(pig, 0.0);
                double over = pig.getY() - boat[0].getBoundingBox().maxY;
                helper.assertTrue(Math.abs(over) < 0.001 && isOn(pig, raft), "after " + i + " ticks on a boat that rises and falls by a hair the pig is " + over + " blocks over it");
            }
            ShipCarry.forceBodiesOff(true);
            try {
                rise(boat[0], 0.003);
                step(pig, 0.0);
            } finally {
                ShipCarry.forceBodiesOff(false);
            }
            helper.assertTrue(pig.getY() < boat[0].getBoundingBox().maxY - 0.05, "without the rule the pig stands on the boat as well: nothing was tested");
            pig.discard();
            boat[0].discard();
            rig.close();
        }).thenSucceed();
    }

    private static void rise(Boat boat, double by) {
        boat.setPos(boat.getX(), boat.getY() + by, boat.getZ());
    }

    /**
     * Stands the pig on {@code top}, only a tenth of a block of its box still over it, and walks it off along z.
     *
     * @param half the distance from the middle of {@code top} to its edge
     * @return how far the pig came down in the step that took it over the edge
     */
    private static double stepOff(GameTestHelper helper, Raft raft, Pig pig, Vec3 top, double half, String from) {
        double edge = half + pig.getBbWidth() / 2.0;
        pig.setPos(top.x, top.y, top.z + edge - 0.1);
        pig.setOldPosAndRot();
        ShipEntities.stepOff(pig, raft.ref);
        for (int i = 0; i < 3; i++) step(pig, 0.0);
        helper.assertTrue(pig.onGround() && Math.abs(pig.getY() - top.y) < 0.05, "the pig doesn't stand on " + from + " but at " + pig.position() + ", its top is at " + top);
        helper.assertTrue(isOn(pig, raft), "the raft doesn't carry the pig that stands on " + from);
        step(pig, 0.3);
        double fell = top.y - pig.getY();
        helper.assertTrue(pig.getZ() > top.z + edge + 0.1, "the pig didn't walk off " + from + ": it is at " + pig.position());
        helper.assertTrue(isOn(pig, raft), "the step off " + from + " took the pig off the raft");
        step(pig, 0.3);
        helper.assertTrue(!pig.onGround() && isOn(pig, raft), "the raft doesn't carry the pig in the air beside " + from);
        return fell;
    }

    private static boolean isOn(Entity body, Raft raft) {
        EntityDraggingInformation info = ShipCarryVs.info(body);
        return ShipEntities.isCarried(body) && info != null && Long.valueOf(raft.ship.getId()).equals(info.getLastShipStoodOn());
    }

    /** One tick of a body: its move ({@code along} z, and gravity's first step down), then VS's drag pass. */
    private static void step(Pig pig, double along) {
        pig.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.0, -0.08, along));
        ShipCarryVs.beforeDrag(List.of(pig));
        EntityDragger.INSTANCE.dragEntitiesWithShips(List.of(pig), false);
    }

    // ---- letting go --------------------------------------------------------------------------------------------------

    /**
     * What leaves a deck is handed the ship's motion once: on a lower deck of the same ship it boards anew (VS takes that
     * motion back out of it), over the stern of a fast ship it keeps it however far the ship went meanwhile, and a boat
     * somebody drives gets it on that player's client alone.
     */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_leave", timeoutTicks = TIMEOUT)
    public static void whatLeavesADeckKeepsTheShipsMotionOnce(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 30);
        if (rig == null) return;
        Raft raft = rig.raft(5, 5);
        if (raft == null) return;
        helper.startSequence().thenWaitUntil(raft::demandReady).thenExecute(() -> {
            Vec3 beside = raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(-4, 1, 2)));
            Vec3 astern = raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(-13, 1, 2)));
            Pig pig = rig.pigOn(raft, raft.corner.offset(2, 0, 2));
            EntityDraggingInformation info = letGo(pig, raft, beside, 0.6);
            helper.assertTrue(info.getTicksSinceStoodOnShip() >= EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES, "the raft still carries the pig beside it");
            helper.assertTrue(info.getAddedMovementLastTick().x() == 0.6, "the pig was handed " + info.getAddedMovementLastTick() + " of the raft's motion");
            info.setLastShipStoodOn(raft.ship.getId());
            helper.assertTrue(info.getShouldImpulseMovement(), "back on the same raft VS leaves the pig the raft's motion on top of the carry");
            helper.assertTrue(letGo(pig, raft, astern, 9.0).getAddedMovementLastTick().x() == 9.0, "a fast raft kept its motion from the pig that went over its stern");
            helper.assertTrue(letGo(pig, raft, astern, 0.6).getAddedMovementLastTick().x() == 0.0, "a pig far from the raft was handed its motion");
            pig.discard();

            Boat boat = new Boat(rig.level, beside.x, beside.y, beside.z);
            rig.level.addFreshEntity(boat);
            helper.assertTrue(letGo(boat, raft, beside, 0.6).getAddedMovementLastTick().x() == 0.6, "an empty boat wasn't handed the raft's motion");
            helper.assertTrue(rig.watcher.startRiding(boat, true), "nobody gets into the boat");
            helper.assertTrue(letGo(boat, raft, beside, 0.6).getAddedMovementLastTick().x() == 0.0, "the server pushes a boat its driver's client moves");
            rig.watcher.stopRiding();
            boat.discard();
            rig.close();
        }).thenSucceed();
    }

    /** {@code body} as one the raft carried by {@code moved} along x in the last tick, now at {@code at}, before VS's next drag pass. */
    private static EntityDraggingInformation letGo(Entity body, Raft raft, Vec3 at, double moved) {
        body.setPos(at);
        EntityDraggingInformation info = ShipCarryVs.info(body);
        info.setLastShipStoodOn(raft.ship.getId());
        info.setTicksSinceStoodOnShip(2);
        info.setAddedMovementLastTick(new Vector3d(moved, 0.0, 0.0));
        ShipCarryVs.beforeDrag(List.of(body));
        return info;
    }

    // ---- a client's word ---------------------------------------------------------------------------------------------

    /**
     * Over a slow connection the server has a player blocks behind the ship they stand on. They are aboard while their client
     * says so with every move, and off the ship when it moves on without that word, or says nothing at all for half a second.
     */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_word", timeoutTicks = TIMEOUT)
    public static void aPlayerIsAboardWhileTheirClientSaysSo(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 31);
        if (rig == null) return;
        Raft raft = rig.raft(5, 5);
        if (raft == null) return;
        helper.startSequence().thenWaitUntil(raft::demandReady).thenExecute(() -> {
            FakePlayer p = rig.watcher;
            Vec3 place = Vec3.atBottomCenterOf(raft.corner.offset(2, 1, 2));
            Vec3 behind = raft.ref.toWorld(place).add(-12.0, 0.0, 0.0);
            for (int tick = 1; tick <= 60; tick++) {
                move(p, raft, place, behind);
                helper.assertTrue(ShipEntities.isCarried(p), "tick " + tick + ": the player isn't aboard, though their client says so");
                Vec3 at = ShipEntities.reportedOnShip(p);
                helper.assertTrue(at != null && at.distanceTo(place) < 1.0e-6, "tick " + tick + ": their place on the raft is " + at);
            }
            ShipCarryVs.broughtAMove(p); // somebody used an item, which sends a move of its own
            move(p, raft, null, behind);
            helper.assertTrue(ShipEntities.isCarried(p), "the use of an item took the player off the raft");
            move(p, raft, null, behind);
            helper.assertTrue(ShipEntities.isCarried(p), "one move too many took the player off the raft");
            move(p, raft, null, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "the client moves on without a word of the raft, and the player is still aboard");
            move(p, raft, place, behind);
            for (int tick = 1; tick <= 10; tick++) {
                pass(p, behind);
                helper.assertTrue(ShipEntities.isCarried(p), tick + " ticks without a packet took the player off the raft");
            }
            pass(p, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "a client that says nothing for half a second is still aboard a raft that isn't under it");
            move(p, raft, place, behind);
            move(p, raft, null, behind); // off the raft with one step, and no other after it
            pass(p, behind);
            pass(p, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "who stepped off and stands still is still carried two ticks later");
            move(p, raft, place, behind);
            helper.assertTrue(ShipEntities.isCarried(p), "back on the raft the player isn't aboard");
            ShipCarryVs.sentAway(p);
            pass(p, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "the server sent the player away, and the raft still carries them");
            ShipCarry.forceWordOff(true);
            move(p, raft, place, behind);
            boolean without = ShipEntities.isCarried(p);
            ShipCarry.forceWordOff(false);
            helper.assertTrue(!without, "with the rule off the player is aboard all the same: nothing was tested");
            rig.close();
        }).thenSucceed();
    }

    /**
     * A client can't be aboard from anywhere: the place it names has to be by the ship, and its move has to lead there. Who is
     * weightless is carried for as long as their client says so, and the server never looks for a ship's edge for a client that did.
     */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_word_place", timeoutTicks = TIMEOUT)
    public static void aWordCountsOnlyByItsShip(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 33);
        if (rig == null) return;
        Raft raft = rig.raft(5, 5);
        if (raft == null) return;
        helper.startSequence().thenWaitUntil(raft::demandReady).thenExecute(() -> {
            FakePlayer p = rig.watcher;
            Vec3 place = Vec3.atBottomCenterOf(raft.corner.offset(2, 1, 2)), leap = place.add(0.0, 10.0, 0.0), away = place.add(0.0, 40.0, 0.0);
            Vec3 behind = raft.ref.toWorld(place).add(-12.0, 0.0, 0.0);
            move(p, raft, leap, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "a client boarded the raft ten blocks above it");
            move(p, raft, place, behind);
            helper.assertTrue(ShipEntities.isCarried(p), "a client on the raft isn't aboard");
            move(p, raft, leap, behind);
            helper.assertTrue(ShipEntities.isCarried(p), "a leap of ten blocks took the player off the raft");
            move(p, raft, away, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "a client is aboard forty blocks above the raft");
            move(p, raft, place, behind.add(-100.0, 0.0, 0.0));
            helper.assertTrue(!ShipEntities.isCarried(p), "a client is aboard, and moves a hundred blocks from there");
            move(p, raft, place, behind);
            Vec3 over = new Vec3(0.0, 0.0, 6.0);
            Vec3 step = EntityDragger.backOff(over, raft.ship, p, rig.level);
            helper.assertTrue(step.equals(over), "the server cut the step of a client that kept itself on the raft to " + step);
            ShipCarryVs.sentAway(p);
            step = EntityDragger.backOff(over, raft.ship, p, rig.level);
            helper.assertTrue(!step.equals(over), "without that word a step over the edge isn't cut either: nothing was tested");
            net.minecraft.resources.ResourceLocation test = new net.minecraft.resources.ResourceLocation("camafy", "rider_test");
            PhysicsOwnership.claim(p, test, PhysicsAspect.MOTION.bit, 100); // steered by another mod, or weightless: these rules leave it alone
            helper.assertTrue(ShipCarry.leftAlone(p), "the claim makes no difference: nothing was tested");
            move(p, raft, place, behind);
            move(p, raft, place, behind);
            move(p, raft, null, behind);
            helper.assertTrue(ShipEntities.isCarried(p), "one move without the word ended the ride");
            move(p, raft, null, behind);
            helper.assertTrue(!ShipEntities.isCarried(p), "the client let go of the raft, and the server carries the player on");
            PhysicsOwnership.release(p, test);
            rig.close();
        }).thenSucceed();
    }

    /** One client tick as the server gets it: the word on the raft (unless {@code place} is null), the move to {@code to}, VS's drag pass. */
    private static void move(ServerPlayer player, Raft raft, @Nullable Vec3 place, Vec3 to) {
        if (place != null) {
            try {
                var handler = VSGamePackets.class.getDeclaredMethod("registerHandlers$lambda$11$lambda$8", PacketPlayerShipMotion.class, VsiPlayer.class);
                handler.setAccessible(true);
                handler.invoke(null, new PacketPlayerShipMotion(raft.ship.getId(), place.x, place.y, place.z, 0.0), ((PlayerDuck) player).vs_getPlayer());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("VS takes a player's place on a ship in some other way now", e);
            }
        }
        ShipCarryVs.moved(player, to);
        pass(player, to);
    }

    private static void pass(ServerPlayer player, Vec3 at) {
        player.setPos(at);
        player.setOldPosAndRot();
        ShipCarryVs.beforeDrag(List.of(player));
        EntityDragger.INSTANCE.dragEntitiesWithShips(List.of(player), false);
    }

    /** VS made a step of NaN out of the step of a sneaking player who doesn't move, and the ship let go of them. */
    @GameTest(template = FLOOR, batch = "camafy_vs_riders_sneak", timeoutTicks = TIMEOUT)
    public static void aSneakingPlayerWhoStandsStillTakesNoStep(GameTestHelper helper) {
        Rig rig = Rig.open(helper, 32);
        if (rig == null) return;
        Raft raft = rig.raft(5, 5);
        if (raft == null) return;
        helper.startSequence().thenWaitUntil(raft::demandReady).thenExecute(() -> {
            rig.watcher.setPos(raft.ref.toWorld(Vec3.atBottomCenterOf(raft.corner.offset(2, 1, 2))));
            Vec3 none = EntityDragger.backOff(Vec3.ZERO, raft.ship, rig.watcher, rig.level);
            helper.assertTrue(none.equals(Vec3.ZERO), "no step at all became " + none);
            Vec3 along = EntityDragger.backOff(new Vec3(0.1, 0.0, 0.0), raft.ship, rig.watcher, rig.level);
            helper.assertTrue(Math.abs(along.x - 0.1) < 1.0e-6 && Math.abs(along.y) < 1.0e-6 && Math.abs(along.z) < 1.0e-6, "a step along the deck became " + along);
            rig.close();
        }).thenSucceed();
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
            return stand(EntityType.PIG.create(level), raft, shipBlock);
        }

        /** Puts a new pig there. */
        <T extends Pig> T stand(T pig, Raft raft, BlockPos shipBlock) {
            Vec3 top = raft.ref.toWorld(new Vec3(shipBlock.getX() + 0.5, shipBlock.getY() + 1.0, shipBlock.getZ() + 0.5));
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
