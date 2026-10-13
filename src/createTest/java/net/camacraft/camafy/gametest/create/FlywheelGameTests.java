package net.camacraft.camafy.gametest.create;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.crank.HandCrankBlockEntity;
import com.simibubi.create.content.kinetics.waterwheel.WaterWheelBlockEntity;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.Locale;

/**
 * Create's flywheel as a real flywheel ({@code compat.create.CreateFlywheels}), with the real Create 6.0.8: a creative
 * motor turns a shaft line east through a flywheel to an end shaft (and, on some lanes, machines after it as a load: a
 * drill is 4 SU per RPM, a fan 2, a press 8). At the defaults a flywheel stores 8192 SU s at 256 RPM ({@code I} = 0.25
 * SU s per RPM squared), takes or gives at most 64 SU per RPM, and coasts from 256 RPM in 120 s (0.53 SU per RPM of
 * friction). Each test builds in a lane of its own far from the test plots. Opt-in: {@code gradlew runGameTestServer
 * -Pcreate}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class FlywheelGameTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLOOR = "create_floor";
    private static final String BATCH = "camafy_create_flywheel";

    private FlywheelGameTests() {
    }

    /** A line: motor, shaft, flywheel, end shaft (and a drill when {@code load}), along +x. */
    private record Line(BlockPos motor, BlockPos flywheel, BlockPos end) {}

    /** Spun up by a 256 RPM motor: the wheel takes about a second (not at once), loading the network while it does. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 800)
    public static void aFlywheelSpinsUpWithItsNetworkAndLoadsIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 0, Load.NONE);
        double[] at5 = {Double.NaN};
        float[] impactWhileSpinningUp = {0.0f};
        long[] start = {0};
        whenTicking(helper, line.motor())
                .thenExecute(() -> {
                    speed(level, line.motor(), 256);
                    start[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    FlywheelSpin wheel = wheel(level, line);
                    long t = level.getGameTime() - start[0];
                    if (t == 5) at5[0] = wheel.camafy$spin();
                    if (t > 2 && t < 15) impactWhileSpinningUp[0] = Math.max(impactWhileSpinningUp[0], wheel.camafy$impact());
                    helper.assertTrue(Math.abs(wheel.camafy$spin()) >= 255.9, "spinning up: " + fmt(wheel.camafy$spin()) + " RPM");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    FlywheelSpin wheel = wheel(level, line);
                    report("spin-up at 256 RPM", "after 5 ticks " + fmt(at5[0]) + " RPM, up to speed after "
                            + (level.getGameTime() - 5 - start[0]) + " ticks; impact while spinning up " + fmt(impactWhileSpinningUp[0])
                            + " SU/RPM, at speed " + fmt(wheel.camafy$impact()));
                    helper.assertTrue(Math.abs(at5[0]) < 128.0, "the wheel was at speed at once: " + at5[0]);
                    helper.assertTrue(impactWhileSpinningUp[0] > 50.0, "spinning up didn't load the network: " + impactWhileSpinningUp[0]);
                    helper.assertTrue(Math.abs(wheel.camafy$impact()) < 5.0, "at speed it still loads the network: " + wheel.camafy$impact());
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * The motor stopped: the network turns on, driven by the wheel, slowing; a drill on the line (4 SU per RPM) slows it
     * about nine times as fast as friction alone.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 500)
    public static void aFlywheelDrivesItsNetworkWhenTheMotorStops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line free = line(helper, 1, Load.NONE);
        Line loaded = line(helper, 2, Load.DRILL);
        float[] firstTick = new float[2];
        whenTicking(helper, free.motor())
                .thenExecute(() -> {
                    speed(level, free.motor(), 64);
                    speed(level, loaded.motor(), 64);
                })
                .thenWaitUntil(() -> helper.assertTrue(Math.abs(wheel(level, free).camafy$spin()) >= 63.9
                        && Math.abs(wheel(level, loaded).camafy$spin()) >= 63.9, "spinning up"))
                .thenExecute(() -> {
                    speed(level, free.motor(), 0);
                    speed(level, loaded.motor(), 0);
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    firstTick[0] = kinetic(level, free.end()).getSpeed();
                    firstTick[1] = kinetic(level, loaded.end()).getSpeed();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    float a = kinetic(level, free.end()).getSpeed();
                    float b = kinetic(level, loaded.end()).getSpeed();
                    report("coasting from 64 RPM", String.format(Locale.ROOT,
                            "end shaft a tick after the motor stopped %.1f / %.1f RPM (free / drill); after 2 s %.1f / %.1f RPM "
                                    + "(wheel %.1f / %.1f, driving %.0f / %.0f)", firstTick[0], firstTick[1], a, b,
                            wheel(level, free).camafy$spin(), wheel(level, loaded).camafy$spin(),
                            wheel(level, free).camafy$drivingSpeed(), wheel(level, loaded).camafy$drivingSpeed()));
                    helper.assertTrue(Math.abs(firstTick[0]) > 60.0 && Math.abs(firstTick[1]) > 60.0,
                            "the network stopped with the motor: " + firstTick[0] + " / " + firstTick[1]);
                    helper.assertTrue(Math.abs(a) < 64.0 && Math.abs(a) > 55.0, "a free wheel's network after 2 s: " + a);
                    helper.assertTrue(Math.abs(b) < Math.abs(a) - 20.0 && Math.abs(b) > 0.0, "the drill didn't slow it more: " + b + " vs " + a);
                })
                .thenSucceed();
    }

    /** Coasting at about 60 RPM, the motor started at 128: it takes over and spins the wheel up to 128. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 500)
    public static void aFasterMotorTakesOverACoastingFlywheel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 3, Load.NONE);
        coasting(helper, line, 64)
                .thenExecute(() -> speed(level, line.motor(), 128))
                .thenWaitUntil(() -> helper.assertTrue(Math.abs(wheel(level, line).camafy$spin()) >= 127.9, "spinning up to 128: "
                        + fmt(wheel(level, line).camafy$spin())))
                .thenExecute(() -> {
                    report("a faster motor on a coasting wheel", "wheel " + fmt(wheel(level, line).camafy$spin()) + " RPM, end shaft "
                            + fmt(kinetic(level, line.end()).getSpeed()) + ", driving " + wheel(level, line).camafy$drivingSpeed());
                    helper.assertTrue(wheel(level, line).camafy$drivingSpeed() == 0.0f, "the wheel still drives");
                    helper.assertTrue(Math.abs(kinetic(level, line.end()).getSpeed()) == 128.0f, "the end shaft isn't at 128");
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * Coasting at 64 RPM with a drill on it, the motor started at 16 the same way round: the wheel keeps driving faster
     * than the motor (an overrunning clutch) until it has slowed to it, then the motor drives; nothing breaks.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 800)
    public static void aSlowerMotorWaitsTillTheFlywheelHasSlowedToIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 4, Load.DRILL);
        float[] overrun = {0.0f};
        long[] t0 = {0};
        coasting(helper, line, 64)
                .thenExecute(() -> {
                    speed(level, line.motor(), 16);
                    t0[0] = level.getGameTime();
                })
                .thenIdle(5)
                .thenExecute(() -> overrun[0] = kinetic(level, line.end()).getSpeed())
                .thenWaitUntil(() -> helper.assertTrue(Math.abs(kinetic(level, line.end()).getSpeed()) <= 16.01f
                        && wheel(level, line).camafy$drivingSpeed() == 0.0f, "still overrun: end shaft "
                        + fmt(kinetic(level, line.end()).getSpeed())))
                .thenExecute(() -> {
                    report("a slower motor on a coasting wheel", "end shaft 5 ticks after the motor started " + fmt(overrun[0])
                            + " RPM; the motor drove after " + (level.getGameTime() - t0[0]) + " ticks; wheel " + fmt(wheel(level, line).camafy$spin()));
                    helper.assertTrue(Math.abs(overrun[0]) > 30.0, "the motor took over at once: " + overrun[0]);
                    helper.assertTrue(level.getBlockState(line.motor()).is(AllBlocks.CREATIVE_MOTOR.get()), "the motor broke");
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * Coasting at 64 RPM, the motor started the other way at 32: nothing breaks (Create would pop a block), the wheel is
     * braked and spun up the other way, and the line ends up turning the motor's way.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 800)
    public static void aMotorTheOtherWayBrakesAndReversesTheFlywheel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 5, Load.NONE);
        float[] before = {0.0f};
        coasting(helper, line, 64)
                .thenExecute(() -> {
                    before[0] = kinetic(level, line.end()).getSpeed();
                    speed(level, line.motor(), -64);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.getBlockState(line.motor()).is(AllBlocks.CREATIVE_MOTOR.get())
                            && level.getBlockState(line.flywheel()).is(AllBlocks.FLYWHEEL.get())
                            && level.getBlockState(line.end()).is(AllBlocks.SHAFT.get()), "a block of the line broke");
                    float now = kinetic(level, line.end()).getSpeed();
                    double spin = wheel(level, line).camafy$spin();
                    helper.assertTrue(now != 0.0f && Math.signum(now) != Math.signum(before[0])
                            && Math.signum(spin) == Math.signum(now) && Math.abs(spin) >= 0.5 * Math.abs(now),
                            "not reversed yet: end shaft " + fmt(now) + ", wheel " + fmt(spin));
                })
                .thenExecute(() -> {
                    report("a motor the other way on a coasting wheel", "end shaft " + fmt(before[0]) + " -> "
                            + fmt(kinetic(level, line.end()).getSpeed()) + " RPM, wheel " + fmt(wheel(level, line).camafy$spin()));
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * Coasting at 64 RPM, the motor started the other way and faster (-128): it becomes a source of its own where the wheel
     * drives, the wheel yields, and the motor's speed must still reach the line: braked and spun up to -128, nothing broken.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 800)
    public static void aFasterMotorTheOtherWayReversesACoastingFlywheel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 21, Load.NONE);
        long[] t = {0};
        coasting(helper, line, 64)
                .thenExecute(() -> {
                    speed(level, line.motor(), -128);
                    t[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> follows(helper, level, line, -128))
                .thenExecute(() -> {
                    report("a faster motor the other way on a coasting wheel", "the line at -128 and the wheel reversed after "
                            + (level.getGameTime() - t[0]) + " ticks; nothing broke");
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /** A coasting wheel's spin and drive are saved; broken while it spins, its network stops and nothing else breaks. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 500)
    public static void aCoastingFlywheelIsSavedAndStopsItsNetworkWhenBroken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 6, Load.NONE);
        CompoundTag[] saved = new CompoundTag[1];
        coasting(helper, line, 64)
                .thenExecute(() -> saved[0] = level.getBlockEntity(line.flywheel()).saveWithoutMetadata())
                .thenExecute(() -> level.destroyBlock(line.flywheel(), false))
                .thenIdle(2)
                .thenExecute(() -> {
                    report("a coasting wheel saved, then broken", "saved spin " + fmt(saved[0].getDouble("CamafySpin")) + ", driving "
                            + saved[0].getFloat("CamafyDriving") + "; end shaft after " + fmt(kinetic(level, line.end()).getSpeed()));
                    helper.assertTrue(saved[0].getDouble("CamafySpin") > 30.0 && saved[0].getFloat("CamafyDriving") != 0.0f,
                            "the coasting wheel wasn't saved: " + saved[0]);
                    helper.assertTrue(kinetic(level, line.end()).getSpeed() == 0.0f, "the end shaft turns on without the wheel");
                })
                .thenSucceed();
    }

    // ---- a source changing its speed while the wheel spins ---------------------------------------------------------
    // The owner: "when I placed a creative motor to power a flywheel, when I tried to increase the speed of the creative
    // motor, since the flywheel was already spinning at the motor's default 16 rpm, it would immediately break my
    // creative motor when I increased the speed, even when it's rotating in the same direction."

    /** A motor at 16 RPM with its wheel spun up to 16, raised to 32 (the owner's case): nothing breaks, the wheel follows. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 400)
    public static void aRunningMotorRaisedFrom16To32KeepsItsFlywheel(GameTestHelper helper) {
        changeWhileSpinning(helper, 7, 32);
    }

    /** The same, raised straight to 256 RPM. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 400)
    public static void aRunningMotorRaisedFrom16To256KeepsItsFlywheel(GameTestHelper helper) {
        changeWhileSpinning(helper, 8, 256);
    }

    /** Lowered to 8 RPM: the motor drives on at 8 at once, the wheel gives its surplus as it slows to it. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 400)
    public static void aRunningMotorLoweredFrom16To8KeepsItsFlywheel(GameTestHelper helper) {
        changeWhileSpinning(helper, 9, 8);
    }

    /** Turned the other way (-16): nothing breaks, the line turns the motor's way, the wheel is braked and reversed. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 400)
    public static void aRunningMotorReversedKeepsItsFlywheel(GameTestHelper helper) {
        changeWhileSpinning(helper, 10, -16);
    }

    /** Set to 0: the wheel drives the line on from the very next tick. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 400)
    public static void aRunningMotorSetTo0LeavesTheFlywheelDriving(GameTestHelper helper) {
        changeWhileSpinning(helper, 11, 0);
    }

    /**
     * The owner's other reading: a coasting wheel (64 RPM, a drill on it), its motor broken and a new creative motor
     * placed (16 RPM by default); once the wheel has slowed to it the motor drives; then raised to 32, 48, and turned the
     * other way: nothing breaks and the wheel follows each time.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 1200)
    public static void aMotorPlacedOnACoastingFlywheelCanBeRaised(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 12, Load.DRILL);
        long[] t = {0};
        coasting(helper, line, 64)
                .thenExecute(() -> {
                    level.destroyBlock(line.motor(), false);
                    level.setBlock(line.motor(), AllBlocks.CREATIVE_MOTOR.getDefaultState()
                            .setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
                    t[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    lineIntact(helper, level, line);
                    helper.assertTrue(wheel(level, line).camafy$drivingSpeed() == 0.0f
                            && kinetic(level, line.end()).getSpeed() == 16.0f, "the placed motor doesn't drive yet: end shaft "
                            + fmt(kinetic(level, line.end()).getSpeed()) + ", wheel " + fmt(wheel(level, line).camafy$spin()));
                })
                .thenExecute(() -> {
                    report("a motor placed on a coasting wheel", "it drove after " + (level.getGameTime() - t[0]) + " ticks");
                    speed(level, line.motor(), 32);
                })
                .thenWaitUntil(() -> follows(helper, level, line, 32))
                .thenExecute(() -> speed(level, line.motor(), 48))
                .thenWaitUntil(() -> follows(helper, level, line, 48))
                .thenExecute(() -> speed(level, line.motor(), -32))
                .thenWaitUntil(() -> follows(helper, level, line, -32))
                .thenExecute(() -> {
                    report("the placed motor raised to 32, 48, then -32", "nothing broke, wheel " + fmt(wheel(level, line).camafy$spin()));
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * A hand crank (8 SU per RPM, 32 RPM while turned) as the source: it spins the wheel up (the wheel's resistance may
     * overstress it for a moment, once, never on and off); let go, the wheel drives on; turned back the other way while the wheel coasts,
     * nothing breaks and the wheel is braked and reversed.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 900)
    public static void aHandCrankSpinsUpAFlywheelAndLetsGo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 13, Load.NONE);
        level.setBlock(line.motor(), AllBlocks.HAND_CRANK.getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST),
                Block.UPDATE_ALL);
        int[] overstressedTicks = {0};
        int[] changes = {0};
        boolean[] was = {false};
        float[] afterLettingGo = {Float.NaN};
        long[] t = {0};
        whenTicking(helper, line.motor())
                .thenExecute(() -> t[0] = level.getGameTime())
                .thenWaitUntil(() -> {
                    crank(level, line.motor(), false);
                    boolean over = kinetic(level, line.end()).isOverStressed();
                    if (over) overstressedTicks[0]++;
                    if (over != was[0]) changes[0]++;
                    was[0] = over;
                    helper.assertTrue(Math.abs(wheel(level, line).camafy$spin()) >= 31.9, "cranking it up: wheel "
                            + fmt(wheel(level, line).camafy$spin()));
                })
                .thenExecute(() -> report("a hand crank spinning a wheel up", "32 RPM after " + (level.getGameTime() - t[0])
                        + " ticks, overstressed for " + overstressedTicks[0] + " of them (" + changes[0] + " changes)"))
                .thenIdle(12) // let go: the crank stops after 10 ticks
                .thenExecute(() -> afterLettingGo[0] = kinetic(level, line.end()).getSpeed())
                .thenExecute(() -> {
                    report("the crank let go", "end shaft " + fmt(afterLettingGo[0]) + ", wheel " + fmt(wheel(level, line).camafy$spin())
                            + " driving " + wheel(level, line).camafy$drivingSpeed());
                    helper.assertTrue(changes[0] <= 2 && overstressedTicks[0] <= 20, "cranking the wheel up overstressed the crank for "
                            + overstressedTicks[0] + " ticks, " + changes[0] + " changes");
                    helper.assertTrue(afterLettingGo[0] != 0.0f && wheel(level, line).camafy$drivingSpeed() != 0.0f,
                            "the wheel doesn't drive after the crank stopped: " + afterLettingGo[0]);
                })
                .thenWaitUntil(() -> {
                    crank(level, line.motor(), true);
                    helper.assertTrue(level.getBlockState(line.motor()).is(AllBlocks.HAND_CRANK.get()), "the crank broke");
                    lineIntact(helper, level, line);
                    double spin = wheel(level, line).camafy$spin();
                    helper.assertTrue(Math.signum(spin) == -Math.signum(afterLettingGo[0]) && Math.abs(spin) > 5.0,
                            "not reversed yet: wheel " + fmt(spin));
                })
                .thenExecute(() -> report("the crank turned back on a coasting wheel", "nothing broke, wheel "
                        + fmt(wheel(level, line).camafy$spin()) + ", end shaft " + fmt(kinetic(level, line.end()).getSpeed())))
                .thenSucceed();
    }

    /**
     * A water wheel (8 RPM, real water) as the source: it spins the wheel up; the water moved to the other side turns it
     * the other way (nothing breaks, the wheel is braked and reversed); the water taken away, the wheel drives on.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 1600)
    public static void aWaterWheelOnAFlywheelStartsReversesAndStops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 20, Load.NONE);
        BlockPos wheel = line.motor();
        level.setBlock(wheel, AllBlocks.WATER_WHEEL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
        // a stream over the wheel: a source walled in on a stone block north of it, over the wheel, down its south side
        stream(level, wheel, Direction.NORTH, true);
        float[] first = {Float.NaN};
        long[] t = {0};
        whenTicking(helper, wheel)
                .thenExecute(() -> t[0] = level.getGameTime())
                .thenWaitUntil(() -> {
                    waterIntact(helper, level, line);
                    helper.assertTrue(Math.abs(wheel(level, line).camafy$spin()) >= 7.9, "the water wheel doesn't spin the wheel up: "
                            + waterReport(level, wheel, line));
                })
                .thenExecute(() -> {
                    first[0] = kinetic(level, line.end()).getSpeed();
                    report("a water wheel spinning a flywheel up", "8 RPM after " + (level.getGameTime() - t[0]) + " ticks: "
                            + waterReport(level, wheel, line));
                    // the stream moved to the other side
                    stream(level, wheel, Direction.NORTH, false);
                    stream(level, wheel, Direction.SOUTH, true);
                    t[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    waterIntact(helper, level, line);
                    double spin = wheel(level, line).camafy$spin();
                    helper.assertTrue(Math.signum(spin) == -Math.signum(first[0]) && Math.abs(spin) >= 7.9,
                            "not reversed yet: " + waterReport(level, wheel, line));
                })
                .thenExecute(() -> {
                    report("the water moved to the other side", "reversed after " + (level.getGameTime() - t[0]) + " ticks, nothing broke: "
                            + waterReport(level, wheel, line));
                    stream(level, wheel, Direction.SOUTH, false);
                    t[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    waterIntact(helper, level, line);
                    helper.assertTrue(kinetic(level, wheel).getGeneratedSpeed() == 0.0f, "the water wheel still turns: "
                            + waterReport(level, wheel, line));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    report("the water taken away", "the water wheel stopped after " + (level.getGameTime() - t[0]) + " ticks: "
                            + waterReport(level, wheel, line));
                    waterIntact(helper, level, line);
                    helper.assertTrue(wheel(level, line).camafy$drivingSpeed() != 0.0f || Math.abs(wheel(level, line).camafy$spin()) < 1.0,
                            "the wheel neither drives nor has stopped");
                })
                .thenSucceed();
    }

    // ---- how fast a load runs a coasting wheel down ------------------------------------------------------------------
    // The owner: "if something is being powered by the flywheel and it takes up stress, the flywheel's speed should die
    // off way faster [...] The more stress on the network, the more the flywheel loses speed."

    /**
     * Six lines spun up to 128 RPM and let coast at once: nothing on one, then a fan (2 SU per RPM), a drill (4), a press
     * (8), four presses (32) and nine (72: more than the wheel's 64, overstressed). The more stress, the sooner it stops:
     * expected 12.6 s, 7.1 s, 3.8 s, 1.0 s and 0.5 s at the defaults; the free one loses about 2.1 RPM a second.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 900)
    public static void theMoreStressTheFasterACoastingFlywheelStops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Load[] loads = {Load.NONE, Load.FAN, Load.DRILL, Load.PRESS, Load.PRESSES_4, Load.PRESSES_9};
        double[] expectedSeconds = {Double.NaN, 12.6, 7.06, 3.75, 0.98, 0.50};
        Line[] lines = new Line[loads.length];
        for (int i = 0; i < loads.length; i++) lines[i] = line(helper, 14 + i, loads[i]);
        long[] stoppedAt = new long[loads.length];
        boolean[] overstressed = new boolean[loads.length];
        long[] t0 = {0};
        double[] freeAt10 = {Double.NaN};
        whenTicking(helper, lines[0].motor())
                .thenExecute(() -> {
                    for (Line l : lines) speed(level, l.motor(), 128);
                })
                .thenWaitUntil(() -> {
                    for (Line l : lines) helper.assertTrue(Math.abs(wheel(level, l).camafy$spin()) >= 127.9, "spinning up");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    for (Line l : lines) speed(level, l.motor(), 0);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    for (int i = 0; i < lines.length; i++) {
                        if (kinetic(level, lines[i].end()).isOverStressed()) overstressed[i] = true;
                        if (stoppedAt[i] == 0 && Math.abs(wheel(level, lines[i]).camafy$spin()) < CreateFlywheels.MIN_RPM) stoppedAt[i] = t;
                    }
                    if (t == 200) freeAt10[0] = wheel(level, lines[0]).camafy$spin();
                    for (int i = 1; i < lines.length; i++) helper.assertTrue(stoppedAt[i] != 0, "still coasting: " + loads[i]);
                    helper.assertTrue(t >= 200, "waiting for 10 s of the free one");
                })
                .thenExecute(() -> {
                    StringBuilder out = new StringBuilder();
                    for (int i = 1; i < lines.length; i++) {
                        out.append(String.format(Locale.ROOT, "%s %.2f s (expected %.2f)%s; ", loads[i], stoppedAt[i] / 20.0,
                                expectedSeconds[i], overstressed[i] ? " overstressed" : ""));
                    }
                    out.append("free after 10 s ").append(fmt(freeAt10[0])).append(" RPM");
                    report("coasting from 128 RPM by load", out.toString());
                    helper.assertTrue(freeAt10[0] > 100.0 && freeAt10[0] < 112.0, "the free wheel after 10 s: " + freeAt10[0]);
                    for (int i = 1; i < lines.length; i++) {
                        double seconds = stoppedAt[i] / 20.0;
                        helper.assertTrue(Math.abs(seconds - expectedSeconds[i]) <= 0.25 * expectedSeconds[i] + 0.15,
                                loads[i] + " stopped after " + seconds + " s, expected " + expectedSeconds[i]);
                        if (i > 1) helper.assertTrue(stoppedAt[i] < stoppedAt[i - 1], loads[i] + " didn't stop sooner than " + loads[i - 1]);
                    }
                    helper.assertTrue(overstressed[5] && !overstressed[4], "only the nine presses should overstress the wheel");
                })
                .thenSucceed();
    }

    // ---- rigs ----------------------------------------------------------------------------------------------------

    /** A rig spun up to {@code rpm} and left coasting (its motor stopped). */
    private static GameTestSequence coasting(GameTestHelper helper, Line line, int rpm) {
        ServerLevel level = helper.getLevel();
        return whenTicking(helper, line.motor())
                .thenExecute(() -> speed(level, line.motor(), rpm))
                .thenWaitUntil(() -> helper.assertTrue(Math.abs(wheel(level, line).camafy$spin()) >= rpm - 0.1, "spinning up"))
                .thenExecute(() -> speed(level, line.motor(), 0))
                .thenIdle(2)
                .thenExecute(() -> helper.assertTrue(wheel(level, line).camafy$drivingSpeed() != 0.0f, "the wheel doesn't drive after the motor stopped"));
    }

    /** What a line turns after its end shaft: nothing, or machines with their stress impact (SU per RPM). */
    private enum Load { NONE, FAN, DRILL, PRESS, PRESSES_4, PRESSES_9 }

    /** A motor at 16 RPM spins its wheel up to 16, then is set to {@code target}: nothing breaks and the wheel follows. */
    private static void changeWhileSpinning(GameTestHelper helper, int lane, int target) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, lane, Load.NONE);
        float[] nextTick = {Float.NaN};
        long[] t0 = {0};
        whenTicking(helper, line.motor())
                .thenExecute(() -> speed(level, line.motor(), 16))
                .thenWaitUntil(() -> helper.assertTrue(Math.abs(wheel(level, line).camafy$spin()) >= 15.9, "spinning up to 16"))
                .thenIdle(5)
                .thenExecute(() -> {
                    speed(level, line.motor(), target);
                    t0[0] = level.getGameTime();
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    lineIntact(helper, level, line);
                    // the shaft between motor and wheel (past the wheel, things turn with the wheel: 0.1.39)
                    nextTick[0] = kinetic(level, line.motor().east()).getSpeed();
                })
                .thenWaitUntil(() -> {
                    if (target == 0) {
                        lineIntact(helper, level, line);
                        helper.assertTrue(wheel(level, line).camafy$drivingSpeed() != 0.0f, "the wheel doesn't drive");
                    } else {
                        follows(helper, level, line, target);
                    }
                })
                .thenExecute(() -> {
                    report("a running motor 16 -> " + target + " RPM with its wheel at 16", "near shaft the next tick "
                            + fmt(nextTick[0]) + "; after " + (level.getGameTime() - t0[0]) + " ticks wheel "
                            + fmt(wheel(level, line).camafy$spin()) + ", end shaft " + fmt(kinetic(level, line.end()).getSpeed())
                            + ", wheel driving " + wheel(level, line).camafy$drivingSpeed() + "; nothing broke");
                    if (target == 0) {
                        helper.assertTrue(nextTick[0] != 0.0f, "the line stopped with the motor before the wheel took over");
                    } else {
                        helper.assertTrue(nextTick[0] == target, "the motor's new speed didn't reach the line at once: " + nextTick[0]);
                    }
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /** Fails (until it holds) unless the line turns at {@code rpm} with the wheel up (or down) to it; fails at once if a block broke. */
    private static void follows(GameTestHelper helper, ServerLevel level, Line line, int rpm) {
        lineIntact(helper, level, line);
        double spin = wheel(level, line).camafy$spin();
        float end = kinetic(level, line.end()).getSpeed();
        helper.assertTrue(end == rpm && Math.abs(spin - rpm) < 0.1 && wheel(level, line).camafy$drivingSpeed() == 0.0f,
                "not following " + rpm + " yet: end shaft " + fmt(end) + ", wheel " + fmt(spin));
    }

    /** Throws (ends the test) if a block of the line broke. */
    private static void lineIntact(GameTestHelper helper, ServerLevel level, Line line) {
        if (!(level.getBlockState(line.motor()).is(AllBlocks.CREATIVE_MOTOR.get()) || level.getBlockState(line.motor()).is(AllBlocks.HAND_CRANK.get()))
                || !level.getBlockState(line.motor().east()).is(AllBlocks.SHAFT.get())
                || !level.getBlockState(line.flywheel()).is(AllBlocks.FLYWHEEL.get())
                || !level.getBlockState(line.end()).is(AllBlocks.SHAFT.get())) {
            helper.fail("a block of the line broke: source " + level.getBlockState(line.motor()).getBlock() + ", shaft "
                    + level.getBlockState(line.motor().east()).getBlock() + ", flywheel " + level.getBlockState(line.flywheel()).getBlock()
                    + ", end " + level.getBlockState(line.end()).getBlock());
        }
    }

    /** Throws (ends the test) if a block of a water wheel line broke. */
    private static void waterIntact(GameTestHelper helper, ServerLevel level, Line line) {
        if (!level.getBlockState(line.motor()).is(AllBlocks.WATER_WHEEL.get())
                || !level.getBlockState(line.motor().east()).is(AllBlocks.SHAFT.get())
                || !level.getBlockState(line.flywheel()).is(AllBlocks.FLYWHEEL.get())
                || !level.getBlockState(line.end()).is(AllBlocks.SHAFT.get())) {
            helper.fail("a block of the line broke: water wheel " + level.getBlockState(line.motor()).getBlock() + ", flywheel "
                    + level.getBlockState(line.flywheel()).getBlock());
        }
    }

    /**
     * A water source on a stone block on the {@code side} of a water wheel, walled in with glass so it can only run over
     * the wheel (water heads for the nearest drop: unwalled it ran off beside its stone), then down the far side; or all
     * of it taken away again.
     */
    private static void stream(ServerLevel level, BlockPos wheel, Direction side, boolean on) {
        BlockPos base = wheel.relative(side);
        BlockPos source = base.above();
        level.setBlock(source, on ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(base, on ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        for (BlockPos wall : new BlockPos[]{source.east(), source.west(), source.relative(side)}) {
            level.setBlock(wall, on ? Blocks.GLASS.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static String waterReport(ServerLevel level, BlockPos wheel, Line line) {
        int flow = level.getBlockEntity(wheel) instanceof WaterWheelBlockEntity w ? w.flowScore : -99;
        return String.format(Locale.ROOT, "flow score %d, water wheel %.1f RPM, flywheel %.1f, end shaft %.1f, above %s, north %s, south %s",
                flow, kinetic(level, wheel).getSpeed(), wheel(level, line).camafy$spin(), kinetic(level, line.end()).getSpeed(),
                level.getFluidState(wheel.above()), level.getFluidState(wheel.north()), level.getFluidState(wheel.south()));
    }

    /** Turns a hand crank as a player's use does (each turn keeps it going 10 ticks). */
    private static void crank(ServerLevel level, BlockPos pos, boolean back) {
        if (level.getBlockEntity(pos) instanceof HandCrankBlockEntity be && be.inUse < 6) be.turn(back);
    }

    private static Line line(GameTestHelper helper, int lane, Load load) {
        ServerLevel level = helper.getLevel();
        CreateFlywheels.on(); // config loaded
        int groundTop = level.getMinBuildHeight() + 4;
        BlockPos o = new BlockPos(6000 + lane * 64, groundTop + 1, 6000);
        for (int cx = (o.getX() - 16) >> 4; cx <= (o.getX() + 32) >> 4; cx++) {
            for (int cz = (o.getZ() - 16) >> 4; cz <= (o.getZ() + 16) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-2, -1, -3), o.offset(16, 4, 3))) {
            level.setBlock(pos, pos.getY() == o.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        BlockPos motor = o;
        level.setBlock(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
        speed(level, motor, 0);
        level.setBlock(o.east(), AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        BlockPos flywheel = o.east(2);
        level.setBlock(flywheel, AllBlocks.FLYWHEEL.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        BlockPos end = o.east(3);
        level.setBlock(end, AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        switch (load) {
            case DRILL -> level.setBlock(o.east(4), AllBlocks.MECHANICAL_DRILL.getDefaultState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
            case FAN -> level.setBlock(o.east(4), AllBlocks.ENCASED_FAN.getDefaultState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
            case PRESS, PRESSES_4, PRESSES_9 -> {
                int n = load == Load.PRESS ? 1 : load == Load.PRESSES_4 ? 4 : 9;
                for (int i = 0; i < n; i++) {
                    level.setBlock(o.east(4 + i), AllBlocks.MECHANICAL_PRESS.getDefaultState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), Block.UPDATE_ALL);
                }
            }
            default -> {
            }
        }
        return new Line(motor, flywheel, end);
    }

    private static GameTestSequence whenTicking(GameTestHelper helper, BlockPos o) {
        return helper.startSequence().thenWaitUntil(() -> helper.assertTrue(helper.getLevel().isPositionEntityTicking(o),
                "the lane doesn't tick yet"));
    }

    private static FlywheelSpin wheel(ServerLevel level, Line line) {
        if (level.getBlockEntity(line.flywheel()) instanceof FlywheelSpin spin) return spin;
        throw new GameTestAssertException("no flywheel (broken, or Camafy's flywheel mixin didn't apply) at " + line.flywheel());
    }

    private static KineticBlockEntity kinetic(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof KineticBlockEntity k) return k;
        throw new GameTestAssertException("no kinetic block (broken?) at " + pos + ": " + level.getBlockState(pos).getBlock());
    }

    private static void speed(ServerLevel level, BlockPos motor, int rpm) {
        if (level.getBlockEntity(motor) instanceof CreativeMotorBlockEntity be) be.generatedSpeed.setValue(rpm);
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static void report(String what, String result) {
        LOGGER.info("[Camafy gametest] {}: {}", what, result);
    }
}
