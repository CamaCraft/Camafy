package net.camacraft.camafy.gametest.create;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.Locale;

/**
 * Lines of real flywheels reversed, joined to a network turning the other way, run down under load, and coasting as a
 * bank (the owner, 2026-10-18: "I had multiple flywheels set up in series and when I started a creative motor going
 * fast, and then flipped the direction to the other way, some of the flywheels in series started stuttering and one
 * started spinning the wrong way then broke"; "When a flywheel is spinning one way and placed on a network spinning
 * another way, it should apply some stress to the network as it's slowed down and then ramped up to speed"; "I had 21
 * flywheels hooked up in series with a create mechanical bearing at the end turning some wool ... broke the creative
 * motor, the available network stress started dropping immediately"; "I put 5 flywheels in series and powered one
 * side then removed the creative motor. They all slowed down but the one I attached the creative motor to started
 * slowly increasing its speed after the others stopped"). A creative motor turns a line east: motor, shaft, then
 * flywheel and shaft n times, then machines. Lanes of their own, far from the plots. Opt-in: {@code gradlew
 * runGameTestServer -Pcreate}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class FlywheelReverseGameTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLOOR = "create_floor";
    private static final String BATCH = "camafy_create_flywheel_reverse";

    private FlywheelReverseGameTests() {
    }

    private record Chain(BlockPos motor, BlockPos[] wheels, BlockPos end, int presses) {}

    /**
     * Four wheels locked at 256 under the motor, the motor turned to -256: every wheel is braked as a load on the motor's
     * network and spun up the other way, one after the other down the line (each one's far side given nothing while it is
     * braked, taken back once it turns the motor's way, and the wheels past it, coasting the old way, yielding to it);
     * nothing breaks, the guard cuts nothing, and the line ends locked at -256 with its end shaft at -256.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void aLineOfFourWheelsReversedByItsMotorReversesWheelByWheel(GameTestHelper helper) {
        reversed(helper, chain(helper, 60, 4, 0), 256, 0).thenSucceed();
    }

    /** The same line, the motor reversed two seconds in, while the wave is still spinning the far wheels up. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void aLineReversedWhileStillSpinningUpReversesWheelByWheel(GameTestHelper helper) {
        reversed(helper, chain(helper, 61, 4, 0), 256, 40).thenSucceed();
    }

    /** Three wheels and two presses past them, reversed at 128: the presses turn the other way in the end, nothing breaks. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void aLineWithPressesPastItReversesWheelByWheel(GameTestHelper helper) {
        reversed(helper, chain(helper, 62, 3, 2), 128, 0).thenSucceed();
    }

    /**
     * A coasting line (three wheels spun up to 128 and the motor stopped, one wheel driving the others) whose motor is
     * started the other way: the owner's "flywheel spinning one way placed on a network spinning another way". The
     * coasting wheel yields, the motor takes the line, and the wheels load the motor's network as they are braked (the
     * network's stress rises above what three idle wheels cost) before they spin up to -128 and lock.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void aCoastingLineJoinedToAMotorTheOtherWayIsBrakedAsALoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 63, 3, 0);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        double[] maxStress = {0.0};
        double[] idleStress = {0.0};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 128))
                .thenWaitUntil(() -> allLocked(helper, level, c, 128))
                .thenExecute(() -> {
                    // three locked wheels cost the motor their bearings' friction: the load a braking adds is above that
                    idleStress[0] = kinetic(level, c.motor()).getOrCreateNetwork().calculateStress();
                    speed(level, c.motor(), 0);
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    boolean driving = false;
                    for (BlockPos w : c.wheels()) driving |= wheel(level, w).camafy$drivingSpeed() != 0.0f;
                    helper.assertTrue(driving, "no wheel drives the line after the motor stopped: " + detail(level, c));
                    trace.append("coasting ").append(detail(level, c));
                    speed(level, c.motor(), -128);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    sound(helper, level, c, cuts);
                    KineticBlockEntity motor = kinetic(level, c.motor());
                    if (motor.hasNetwork() && motor.getTheoreticalSpeed() != 0.0f) {
                        maxStress[0] = Math.max(maxStress[0], motor.getOrCreateNetwork().calculateStress());
                    }
                    if (t <= 60 && t % 5 == 0 || t % 100 == 0) trace.append(String.format(Locale.ROOT, "; t%d stress %.0f %s", t,
                            motor.hasNetwork() ? motor.getOrCreateNetwork().calculateStress() : -1.0, detail(level, c)));
                    allLocked(helper, level, c, -128);
                })
                .thenExecute(() -> {
                    report("a coasting line of three wheels joined to its motor turned the other way", String.format(Locale.ROOT,
                            "locked at -128 after %d ticks; the motor's network stress peaked at %.0f SU (idle: %.0f); %s",
                            level.getGameTime() - t0[0], maxStress[0], idleStress[0], trace));
                    helper.assertTrue(maxStress[0] > idleStress[0] + 64.0, "the wheels were never a load on the motor while braked: peak "
                            + maxStress[0] + " SU, idle " + idleStress[0]);
                    speed(level, c.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * Twenty-one wheels and a mechanical bearing turning a wool block, all at 256, the motor broken (the owner's bank):
     * the line is one body from the first tick (its capacity the torque of all 21 wheels at its speed), the bearing
     * keeps turning, nothing overstresses, and the capacity falls only with the speed over 20 s (the energy going by the
     * bearing's draw and the bearings' friction), never in a step.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void aBankOf21WheelsKeepsItsCapacityAsItCoasts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 64, 21, 0);
        BlockPos bearing = c.end().east();
        level.setBlock(bearing, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(bearing.east(), Blocks.WHITE_WOOL.defaultBlockState(), Block.UPDATE_ALL);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        double[] capAtStart = {0.0};
        double[] minPerRpm = {Double.MAX_VALUE};
        double[] maxPerRpmDrop = {0.0};
        double[] lastPerRpm = {Double.NaN};
        double[] maxRise = {0.0};
        float[] lastEnd = {Float.NaN};
        double[] energyAtStart = {0.0};
        boolean[] bearingRan = {false};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> {
                    speed(level, c.motor(), 256);
                    if (level.getBlockEntity(bearing) instanceof MechanicalBearingBlockEntity be) be.assemble();
                })
                .thenWaitUntil(() -> allLocked(helper, level, c, 256))
                .thenIdle(20)
                .thenExecute(() -> {
                    bearingRan[0] = level.getBlockEntity(bearing) instanceof MechanicalBearingBlockEntity be && be.isRunning();
                    energyAtStart[0] = energy(level, c);
                    trace.append("at the break: bearing ").append(kinetic(level, bearing).getSpeed()).append(" RPM, running ").append(bearingRan[0])
                            .append(", motor network capacity ").append(fmt(kinetic(level, c.motor()).getOrCreateNetwork().calculateCapacity()));
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    intact(helper, level, c, true);
                    if (CreateFlywheels.propagationCuts() != cuts) helper.fail("the propagation guard cut a loop off: " + CreateFlywheels.lastPropagationCut());
                    KineticBlockEntity end = kinetic(level, c.end());
                    helper.assertFalse(end.isOverStressed(), "the line overstressed at t" + t + ": " + detail(level, c));
                    helper.assertTrue(end.getSpeed() != 0.0f, "the end shaft stopped at t" + t + ": " + detail(level, c));
                    KineticNetwork network = end.hasNetwork() ? end.getOrCreateNetwork() : null;
                    double capacity = network == null ? 0.0 : network.calculateCapacity();
                    double stress = network == null ? 0.0 : network.calculateStress();
                    double perRpm = capacity / Math.abs(end.getTheoreticalSpeed());
                    if (t == 1) capAtStart[0] = capacity;
                    if (t >= 1) {
                        minPerRpm[0] = Math.min(minPerRpm[0], perRpm);
                        if (!Double.isNaN(lastPerRpm[0])) maxPerRpmDrop[0] = Math.max(maxPerRpmDrop[0], lastPerRpm[0] - perRpm);
                        lastPerRpm[0] = perRpm;
                        float e = Math.abs(end.getSpeed());
                        if (!Float.isNaN(lastEnd[0])) maxRise[0] = Math.max(maxRise[0], e - lastEnd[0]);
                        lastEnd[0] = e;
                    }
                    if (t == 1 || t % 100 == 0) trace.append(String.format(Locale.ROOT, "; t%d capacity %.0f SU (%.0f per RPM), stress %.0f, end %.1f RPM, energy %.0f, bearing %.1f",
                            t, capacity, perRpm, stress, end.getSpeed(), energy(level, c), kinetic(level, bearing).getSpeed()));
                    helper.assertTrue(t >= 400, "coasting");
                })
                .thenExecute(() -> {
                    double expectedPerRpm = CreateFlywheels.torque() * c.wheels().length;
                    report("21 wheels and a bearing turning wool, the motor broken at 256", String.format(Locale.ROOT,
                            "capacity the tick after %.0f SU (%.0f per RPM expected from %d wheels), lowest %.0f per RPM, largest drop %.1f per RPM a tick, "
                                    + "end shaft never rose by more than %.2f RPM a tick, energy %.0f -> %.0f SU s over 20 s; %s",
                            capAtStart[0], expectedPerRpm, c.wheels().length, minPerRpm[0], maxPerRpmDrop[0], maxRise[0], energyAtStart[0], energy(level, c), trace));
                    helper.assertTrue(capAtStart[0] >= 0.95 * expectedPerRpm * 250.0, "the bank's capacity the tick after the break: " + capAtStart[0]
                            + " SU, expected about " + expectedPerRpm * 256.0);
                    helper.assertTrue(minPerRpm[0] >= 0.9 * expectedPerRpm, "the bank lost wheels as it coasted: " + minPerRpm[0] + " SU per RPM at the least");
                    helper.assertTrue(maxRise[0] <= 0.5, "the line sped up while coasting: " + maxRise[0]);
                    helper.assertTrue(bearingRan[0], "the bearing didn't assemble its wool");
                })
                .thenSucceed();
    }

    /**
     * Six wheels, the motor deleted two seconds into the wave (221/150/80/36/14/5 RPM): the wheels pass their energy
     * between themselves without overstressing (the fastest drives, the others take what it can spare), and the line is
     * one body within ten seconds (each clutch has a second's time constant), turning at about the momentum average less
     * friction (0.1.42 lost it all: the driver
     * paid its whole capacity to an overstressed network while the others took a fraction, and the line was still after
     * 20 s).
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void theMotorDeletedDuringTheWaveLeavesTheLineCoastingAsOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 65, 6, 0);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        double[] momentum = {0.0};
        int[] overstressedTicks = {0};
        double[] at5s = {0.0};
        double[] spreadAt10s = {0.0};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 256))
                .thenIdle(40)
                .thenExecute(() -> {
                    double sum = 0.0;
                    for (BlockPos w : c.wheels()) sum += Math.abs(spin(level, w));
                    momentum[0] = sum / c.wheels().length;
                    trace.append("at the deletion ").append(detail(level, c));
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    sound(helper, level, c, cuts);
                    noGhosts(helper, level, c, t);
                    if (kinetic(level, c.end()).isOverStressed()) overstressedTicks[0]++;
                    if (t % 20 == 0 && t <= 120 || t % 100 == 0) trace.append("; t").append(t).append(' ').append(detail(level, c));
                    if (t == 100) at5s[0] = mean(spinsOf(level, c));
                    if (t == 200) {
                        double[] spins = spinsOf(level, c);
                        spreadAt10s[0] = max(spins) - min(spins);
                    }
                    helper.assertTrue(t >= 400, "coasting");
                })
                .thenExecute(() -> {
                    double[] spins = spinsOf(level, c);
                    report("six wheels, the motor deleted during the wave", String.format(Locale.ROOT,
                            "momentum average at the deletion %.1f RPM; after 5 s mean %.1f, after 10 s %.1f RPM apart, after 20 s %s; overstressed on %d ticks; %s",
                            momentum[0], at5s[0], spreadAt10s[0], fmtAll(spins), overstressedTicks[0], trace));
                    // momentum is kept between the wheels: friction alone takes 256 / flywheelCoastSeconds RPM a second
                    double friction = CreateFlywheels.TOP_RPM / 120.0;
                    helper.assertTrue(overstressedTicks[0] == 0, "the line overstressed itself for " + overstressedTicks[0] + " ticks");
                    helper.assertTrue(at5s[0] >= 0.8 * (momentum[0] - 5 * friction), "the line lost its momentum: mean " + at5s[0]
                            + " RPM after 5 s of a momentum average of " + momentum[0]);
                    helper.assertTrue(spreadAt10s[0] <= 10.0, "the line isn't one body after 10 s: " + spreadAt10s[0] + " RPM apart");
                    helper.assertTrue(max(spins) - min(spins) <= 4.0 && min(spins) >= 0.8 * (momentum[0] - 20 * friction),
                            "the line after 20 s: " + fmtAll(spins));
                })
                .thenSucceed();
    }

    /**
     * Five wheels and four presses, the motor broken at 128: the line runs down under the presses and stops; no wheel
     * ever gains spin while its shaft stands still or its network is overstressed (the owner's wheel "slowly increasing
     * its speed after the others stopped ... only itself"), and once the end shaft has stopped every wheel is at rest.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void aLineRunDownUnderLoadStopsWithoutAWheelClimbing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 66, 5, 4);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        long[] endStoppedAt = {-1};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 128))
                .thenWaitUntil(() -> allLocked(helper, level, c, 128))
                .thenIdle(10)
                .thenExecute(() -> {
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    intact(helper, level, c, true);
                    if (CreateFlywheels.propagationCuts() != cuts) helper.fail("the propagation guard cut a loop off: " + CreateFlywheels.lastPropagationCut());
                    noGhosts(helper, level, c, t);
                    float end = kinetic(level, c.end()).getSpeed();
                    if (end == 0.0f && endStoppedAt[0] < 0) endStoppedAt[0] = t;
                    if (end != 0.0f) endStoppedAt[0] = -1;
                    if (t % 20 == 0 && t <= 200 || t % 100 == 0) trace.append("; t").append(t).append(' ').append(detail(level, c));
                    helper.assertTrue(endStoppedAt[0] >= 0 && t >= endStoppedAt[0] + 200, "running down under four presses");
                })
                .thenExecute(() -> {
                    double[] spins = spinsOf(level, c);
                    report("five wheels and four presses, the motor broken at 128", String.format(Locale.ROOT,
                            "the end shaft stopped after %.2f s; wheels 10 s later %s; %s", endStoppedAt[0] / 20.0, fmtAll(spins), trace));
                    for (BlockPos w : c.wheels()) {
                        helper.assertTrue(Math.abs(spin(level, w)) < CreateFlywheels.MIN_RPM, "a wheel still spins with the line stopped: " + detail(level, c));
                    }
                })
                .thenSucceed();
    }

    /**
     * The owner's five wheels with nothing on them, powered from one end at 64 RPM and the motor broken: the line coasts
     * down to rest on its bearings' friction and stays there; no wheel ever gains spin while its shaft is still, and once
     * every wheel is at rest, what the server last sent its clients for each (the spin it draws and the rate it draws
     * on by) is 0 and 0, so no client runs a wheel on from rest (the owner: "the one I attached the creative motor to
     * started slowly increasing its speed after the others stopped").
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 3000)
    public static void fiveFreeWheelsCoastToRestAndStayThere(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 68, 5, 0);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        long[] restAt = {-1};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 64))
                .thenWaitUntil(() -> allLocked(helper, level, c, 64))
                .thenIdle(10)
                .thenExecute(() -> {
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    intact(helper, level, c, true);
                    if (CreateFlywheels.propagationCuts() != cuts) helper.fail("the propagation guard cut a loop off: " + CreateFlywheels.lastPropagationCut());
                    noGhosts(helper, level, c, t);
                    boolean rest = true;
                    for (BlockPos w : c.wheels()) rest &= Math.abs(spin(level, w)) < CreateFlywheels.MIN_RPM && kinetic(level, w).getTheoreticalSpeed() == 0.0f;
                    if (rest && restAt[0] < 0) restAt[0] = t;
                    if (!rest) restAt[0] = -1;
                    if (t % 100 == 0) trace.append("; t").append(t).append(' ').append(detail(level, c));
                    helper.assertTrue(restAt[0] >= 0 && t >= restAt[0] + 200, "coasting to rest");
                })
                .thenExecute(() -> {
                    StringBuilder sent = new StringBuilder();
                    for (BlockPos w : c.wheels()) {
                        double[] s = wheel(level, w).camafy$sentToClients();
                        sent.append(String.format(Locale.ROOT, " [%.2f, %.3f]", s[0], s[1]));
                        helper.assertTrue(s[0] == 0.0 && s[1] == 0.0, "a wheel at rest was last sent to its clients as spin " + s[0] + ", rate " + s[1] + ": " + detail(level, c));
                    }
                    report("five free wheels coasting to rest from 64 RPM", String.format(Locale.ROOT,
                            "at rest after %.1f s; last sent to clients (spin, rate):%s%s", restAt[0] / 20.0, sent, trace));
                })
                .thenSucceed();
    }

    /**
     * Motors at both ends of a line of three wheels, turned against each other (the first at 128, the second set so its
     * shaft turns the other way): no block breaks and the guard cuts nothing; each motor keeps its own shaft (the far
     * faces slip between the two trees), as 0.1.42's far-face rule has it.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 1200)
    public static void motorsAtBothEndsTurnedAgainstEachOtherBreakNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 67, 3, 0);
        BlockPos motor2 = c.end().east();
        level.setBlock(motor2, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST), Block.UPDATE_ALL);
        speed(level, motor2, 0);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 128))
                .thenWaitUntil(() -> allLocked(helper, level, c, 128))
                .thenExecute(() -> {
                    // facing west, a positive value turns its shaft the other way than the first motor's
                    speed(level, motor2, 128);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    intact(helper, level, c, false);
                    helper.assertTrue(level.getBlockState(motor2).is(AllBlocks.CREATIVE_MOTOR.get()), "the second motor broke");
                    if (CreateFlywheels.propagationCuts() != cuts) helper.fail("the propagation guard cut a loop off: " + CreateFlywheels.lastPropagationCut());
                    if (t % 100 == 0) trace.append(String.format(Locale.ROOT, "; t%d motor2 %.0f %s", t, kinetic(level, motor2).getSpeed(), detail(level, c)));
                    helper.assertTrue(t >= 600, "running against each other");
                })
                .thenExecute(() -> {
                    report("motors at both ends turned against each other", "nothing broke in 30 s" + trace);
                    helper.assertTrue(kinetic(level, c.motor()).getSpeed() != 0.0f && kinetic(level, motor2).getSpeed() != 0.0f, "a motor stopped");
                    speed(level, c.motor(), 0);
                    speed(level, motor2, 0);
                })
                .thenSucceed();
    }

    // ---- the reversal ------------------------------------------------------------------------------------------

    /** The motor at {@code rpm}, after {@code afterTicks} (0: once every wheel is locked) turned to {@code -rpm}, and the line watched until it has reversed. */
    private static GameTestSequence reversed(GameTestHelper helper, Chain c, int rpm, int afterTicks) {
        ServerLevel level = helper.getLevel();
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        long[] flipped = new long[c.wheels().length];
        double[] maxStress = {0.0};
        double[] idleStress = {0.0};
        double[] brakingStress = {Double.MAX_VALUE};
        StringBuilder trace = new StringBuilder();
        GameTestSequence s = whenTicking(helper, c.motor()).thenExecute(() -> speed(level, c.motor(), rpm));
        if (afterTicks > 0) s = s.thenIdle(afterTicks);
        else s = s.thenWaitUntil(() -> allLocked(helper, level, c, rpm)).thenIdle(10);
        return s.thenExecute(() -> {
                    idleStress[0] = kinetic(level, c.motor()).getOrCreateNetwork().calculateStress();
                    trace.append("at the flip ").append(detail(level, c));
                    speed(level, c.motor(), -rpm);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    sound(helper, level, c, cuts);
                    KineticBlockEntity motor = kinetic(level, c.motor());
                    if (motor.hasNetwork() && motor.getTheoreticalSpeed() != 0.0f) {
                        double stress = motor.getOrCreateNetwork().calculateStress();
                        maxStress[0] = Math.max(maxStress[0], stress);
                        // the first wheel still turning the old way: it is braked, a load on the motor
                        if (t >= 2 && spin(level, c.wheels()[0]) * rpm > CreateFlywheels.MIN_RPM) brakingStress[0] = Math.min(brakingStress[0], stress);
                    }
                    for (int i = 0; i < c.wheels().length; i++) {
                        if (flipped[i] == 0 && spin(level, c.wheels()[i]) * rpm < -CreateFlywheels.MIN_RPM) flipped[i] = t;
                    }
                    if (t <= 100 && t % 10 == 0 || t % 100 == 0) trace.append(String.format(Locale.ROOT, "; t%d stress %.0f %s", t,
                            motor.hasNetwork() ? motor.getOrCreateNetwork().calculateStress() : -1.0, detail(level, c)));
                    allLocked(helper, level, c, -rpm);
                    helper.assertTrue(kinetic(level, c.end()).getTheoreticalSpeed() == -rpm, "the end shaft isn't at " + -rpm + " yet: " + detail(level, c));
                    for (int i = 0; i < c.presses(); i++) {
                        helper.assertTrue(kinetic(level, c.end().east(1 + i)).getTheoreticalSpeed() == -rpm, "a press isn't at " + -rpm + " yet");
                    }
                })
                .thenExecute(() -> {
                    StringBuilder when = new StringBuilder();
                    for (int i = 0; i < flipped.length; i++) when.append(i > 0 ? ", " : "").append(String.format(Locale.ROOT, "%.1f s", flipped[i] / 20.0));
                    report(c.wheels().length + " wheels" + (c.presses() > 0 ? " and " + c.presses() + " presses" : "") + " at " + rpm + ", the motor turned to " + -rpm
                            + (afterTicks > 0 ? " after " + afterTicks + " ticks" : " once locked"), String.format(Locale.ROOT,
                            "the line at %d after %.1f s; each wheel turned round after %s; the motor's network stress peaked at %.0f SU (at the flip %.0f), "
                                    + "at least %.0f while the first wheel was braked; nothing broke; %s",
                            -rpm, (level.getGameTime() - t0[0]) / 20.0, when, maxStress[0], idleStress[0], brakingStress[0], trace));
                    // braking one wheel at full torque loads the motor by its torque at the motor's speed
                    helper.assertTrue(brakingStress[0] != Double.MAX_VALUE && brakingStress[0] >= 0.5 * CreateFlywheels.torque() * rpm,
                            "the first wheel wasn't a load on the motor while it was braked: " + brakingStress[0] + " SU at the least");
                    for (int i = 1; i < flipped.length; i++) helper.assertTrue(flipped[i] >= flipped[i - 1], "the wheels didn't reverse in order: " + when);
                    speed(level, c.motor(), 0);
                });
    }

    // ---- checks --------------------------------------------------------------------------------------------------

    /**
     * Every tick: no block of the line broke (the motor may be gone), the guard cut nothing off, no driven wheel hands
     * its far side a speed against its own shaft (a braked wheel drives nothing), and every block a wheel's far face
     * drives turns at what the wheel hands it.
     */
    private static void sound(GameTestHelper helper, ServerLevel level, Chain c, long cutsBefore) {
        intact(helper, level, c, !level.getBlockState(c.motor()).is(AllBlocks.CREATIVE_MOTOR.get()));
        if (CreateFlywheels.propagationCuts() != cutsBefore) helper.fail("the propagation guard cut a loop off: " + CreateFlywheels.lastPropagationCut());
        for (BlockPos w : c.wheels()) {
            KineticBlockEntity k = kinetic(level, w);
            FlywheelSpin f = wheel(level, w);
            if (!k.hasSource()) continue;
            float out = f.camafy$outSpeed();
            float shaft = k.getTheoreticalSpeed();
            if (out != 0.0f && shaft != 0.0f && Math.signum(out) != Math.signum(shaft)) {
                helper.fail("a wheel hands its far side " + out + " against its shaft at " + shaft + ": " + detail(level, c));
            }
            for (KineticBlockEntity n : net.camacraft.camafy.mixin.create.RotationPropagatorAccessor.camafy$connectedNeighbours(k)) {
                if (!n.hasSource() || !n.source.equals(w)) continue;
                float expected = net.camacraft.camafy.mixin.create.RotationPropagatorAccessor.camafy$conveyed(k, n);
                if (expected != n.getTheoreticalSpeed()) {
                    helper.fail("a far side turns " + n.getTheoreticalSpeed() + " but its wheel hands it " + expected + ": " + detail(level, c));
                }
            }
        }
    }

    private static final java.util.Map<BlockPos, Double> LAST_SPIN = new java.util.HashMap<>();

    /** No wheel gains spin while its shaft stands still or its network is overstressed (the owner's climbing wheel). */
    private static void noGhosts(GameTestHelper helper, ServerLevel level, Chain c, long t) {
        for (BlockPos w : c.wheels()) {
            KineticBlockEntity k = kinetic(level, w);
            double now = Math.abs(spin(level, w));
            Double before = t == 0 ? null : LAST_SPIN.get(w);
            LAST_SPIN.put(w, now);
            if (before == null) continue;
            boolean still = k.getTheoreticalSpeed() == 0.0f || k.isOverStressed();
            if (still && now > before + 0.05) {
                helper.fail(String.format(Locale.ROOT, "a wheel gained spin (%.2f -> %.2f) with its shaft %s at t%d: %s", before, now,
                        k.isOverStressed() ? "overstressed" : "still", t, detail(level, c)));
            }
        }
    }

    private static void allLocked(GameTestHelper helper, ServerLevel level, Chain c, int rpm) {
        intact(helper, level, c, false);
        for (BlockPos w : c.wheels()) {
            FlywheelSpin f = wheel(level, w);
            helper.assertTrue(f.camafy$locked() && Math.abs(f.camafy$spin() - rpm) <= 0.1, "not locked at " + rpm + " yet: " + detail(level, c));
        }
    }

    // ---- rigs ----------------------------------------------------------------------------------------------------

    /** Motor, shaft, then {@code n} times flywheel and shaft, then {@code presses} mechanical presses, along +x. */
    private static Chain chain(GameTestHelper helper, int lane, int n, int presses) {
        ServerLevel level = helper.getLevel();
        CreateFlywheels.on(); // config loaded
        int groundTop = level.getMinBuildHeight() + 4;
        BlockPos o = new BlockPos(6000 + lane * 64, groundTop + 1, 6000);
        int length = 4 + 2 * n + presses + 4;
        for (int cx = (o.getX() - 16) >> 4; cx <= (o.getX() + length + 16) >> 4; cx++) {
            for (int cz = (o.getZ() - 16) >> 4; cz <= (o.getZ() + 16) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-2, -1, -3), o.offset(length, 4, 3))) {
            level.setBlock(pos, pos.getY() == o.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        level.setBlock(o, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
        speed(level, o, 0);
        level.setBlock(o.east(), AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        BlockPos[] wheels = new BlockPos[n];
        BlockPos end = o.east();
        for (int i = 0; i < n; i++) {
            wheels[i] = o.east(2 + 2 * i);
            level.setBlock(wheels[i], AllBlocks.FLYWHEEL.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
            end = wheels[i].east();
            level.setBlock(end, AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        }
        for (int i = 0; i < presses; i++) {
            level.setBlock(end.east(1 + i), AllBlocks.MECHANICAL_PRESS.getDefaultState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), Block.UPDATE_ALL);
        }
        return new Chain(o, wheels, end, presses);
    }

    private static void intact(GameTestHelper helper, ServerLevel level, Chain c, boolean motorGone) {
        StringBuilder broken = new StringBuilder();
        if (!motorGone && !level.getBlockState(c.motor()).is(AllBlocks.CREATIVE_MOTOR.get())) broken.append(" motor");
        if (!level.getBlockState(c.motor().east()).is(AllBlocks.SHAFT.get())) broken.append(" first shaft");
        for (int i = 0; i < c.wheels().length; i++) {
            if (!level.getBlockState(c.wheels()[i]).is(AllBlocks.FLYWHEEL.get())) broken.append(" wheel").append(i);
            if (i < c.wheels().length - 1 && !level.getBlockState(c.wheels()[i].east()).is(AllBlocks.SHAFT.get())) broken.append(" shaft").append(i);
        }
        if (!level.getBlockState(c.end()).is(AllBlocks.SHAFT.get())) broken.append(" end shaft");
        for (int i = 0; i < c.presses(); i++) {
            if (!level.getBlockState(c.end().east(1 + i)).is(AllBlocks.MECHANICAL_PRESS.get())) broken.append(" press").append(i);
        }
        if (!broken.isEmpty()) helper.fail("blocks of the line broke:" + broken);
    }

    private static GameTestSequence whenTicking(GameTestHelper helper, BlockPos o) {
        return helper.startSequence().thenWaitUntil(() -> helper.assertTrue(helper.getLevel().isPositionEntityTicking(o),
                "the lane doesn't tick yet"));
    }

    private static FlywheelSpin wheel(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof FlywheelSpin spin) return spin;
        throw new GameTestAssertException("no flywheel (broken, or Camafy's flywheel mixin didn't apply) at " + pos);
    }

    private static double spin(ServerLevel level, BlockPos pos) {
        return wheel(level, pos).camafy$spin();
    }

    private static double[] spinsOf(ServerLevel level, Chain c) {
        double[] out = new double[c.wheels().length];
        for (int i = 0; i < out.length; i++) out[i] = Math.abs(spin(level, c.wheels()[i]));
        return out;
    }

    /** The energy (SU seconds) every wheel of the line holds together. */
    private static double energy(ServerLevel level, Chain c) {
        double e = 0.0;
        for (BlockPos w : c.wheels()) e += CreateFlywheels.energy(spin(level, w));
        return e;
    }

    /** Each wheel: spin, L locked, D driving (its speed), S has a source, its far speed, its network speed. */
    private static String detail(ServerLevel level, Chain c) {
        StringBuilder out = new StringBuilder("[");
        for (BlockPos w : c.wheels()) {
            FlywheelSpin f = wheel(level, w);
            KineticBlockEntity k = kinetic(level, w);
            out.append(String.format(Locale.ROOT, "%.1f%s%s%s o%.0f n%.0f%s, ", f.camafy$spin(), f.camafy$locked() ? "L" : "",
                    f.camafy$drivingSpeed() != 0.0f ? "D" + f.camafy$drivingSpeed() : "", k.hasSource() ? "S" : "", f.camafy$outSpeed(),
                    k.getTheoreticalSpeed(), k.isOverStressed() ? "!" : ""));
        }
        return out.append("end ").append(kinetic(level, c.end()).getTheoreticalSpeed()).append(']').toString();
    }

    private static KineticBlockEntity kinetic(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof KineticBlockEntity k) return k;
        throw new GameTestAssertException("no kinetic block (broken?) at " + pos + ": " + level.getBlockState(pos).getBlock());
    }

    private static void speed(ServerLevel level, BlockPos motor, int rpm) {
        if (level.getBlockEntity(motor) instanceof CreativeMotorBlockEntity be) be.generatedSpeed.setValue(rpm);
    }

    private static double min(double[] v) {
        double m = Double.MAX_VALUE;
        for (double x : v) m = Math.min(m, x);
        return m;
    }

    private static double max(double[] v) {
        double m = -Double.MAX_VALUE;
        for (double x : v) m = Math.max(m, x);
        return m;
    }

    private static double mean(double[] v) {
        double s = 0.0;
        for (double x : v) s += x;
        return v.length == 0 ? 0.0 : s / v.length;
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String fmtAll(double[] values) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) out.append(", ");
            out.append(String.format(Locale.ROOT, "%.1f", values[i]));
        }
        return out.append(']').toString();
    }

    private static void report(String what, String result) {
        LOGGER.info("[Camafy gametest] {}: {}", what, result);
    }
}
