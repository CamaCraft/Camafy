package net.camacraft.camafy.gametest.create;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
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
 * motor turns a shaft line east through a flywheel to an end shaft (and, on some lanes, a mechanical drill as a load:
 * 4 SU per RPM). At the defaults a flywheel stores 32768 SU s at 256 RPM ({@code I} = 1 SU s per RPM squared), takes or
 * gives at most 64 SU per RPM, and coasts from 256 RPM in 120 s (2.1 SU per RPM of friction). Each test builds in a lane of
 * its own far from the test plots. Opt-in: {@code gradlew runGameTestServer -Pcreate}.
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

    /** Spun up by a 64 RPM motor: the wheel takes about a second (not at once), loading the network while it does. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 300)
    public static void aFlywheelSpinsUpWithItsNetworkAndLoadsIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 0, false);
        double[] at5 = {Double.NaN};
        float[] impactWhileSpinningUp = {0.0f};
        long[] start = {0};
        whenTicking(helper, line.motor())
                .thenExecute(() -> {
                    speed(level, line.motor(), 64);
                    start[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    FlywheelSpin wheel = wheel(level, line);
                    long t = level.getGameTime() - start[0];
                    if (t == 5) at5[0] = wheel.camafy$spin();
                    if (t > 2 && t < 15) impactWhileSpinningUp[0] = Math.max(impactWhileSpinningUp[0], wheel.camafy$impact());
                    helper.assertTrue(Math.abs(wheel.camafy$spin()) >= 63.9, "spinning up: " + fmt(wheel.camafy$spin()) + " RPM");
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    FlywheelSpin wheel = wheel(level, line);
                    report("spin-up at 64 RPM", "after 5 ticks " + fmt(at5[0]) + " RPM, up to speed after "
                            + (level.getGameTime() - 5 - start[0]) + " ticks; impact while spinning up " + fmt(impactWhileSpinningUp[0])
                            + " SU/RPM, at speed " + fmt(wheel.camafy$impact()));
                    helper.assertTrue(Math.abs(at5[0]) < 32.0, "the wheel was at speed at once: " + at5[0]);
                    helper.assertTrue(impactWhileSpinningUp[0] > 50.0, "spinning up didn't load the network: " + impactWhileSpinningUp[0]);
                    helper.assertTrue(Math.abs(wheel.camafy$impact()) < 5.0, "at speed it still loads the network: " + wheel.camafy$impact());
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * The motor stopped: the network turns on, driven by the wheel, slowing; a drill on the line (4 SU per RPM) slows it
     * about three times as fast as friction alone.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 500)
    public static void aFlywheelDrivesItsNetworkWhenTheMotorStops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line free = line(helper, 1, false);
        Line loaded = line(helper, 2, true);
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
                .thenIdle(100)
                .thenExecute(() -> {
                    float a = kinetic(level, free.end()).getSpeed();
                    float b = kinetic(level, loaded.end()).getSpeed();
                    report("coasting from 64 RPM", String.format(Locale.ROOT,
                            "end shaft a tick after the motor stopped %.1f / %.1f RPM (free / drill); after 5 s %.1f / %.1f RPM "
                                    + "(wheel %.1f / %.1f, driving %.0f / %.0f)", firstTick[0], firstTick[1], a, b,
                            wheel(level, free).camafy$spin(), wheel(level, loaded).camafy$spin(),
                            wheel(level, free).camafy$drivingSpeed(), wheel(level, loaded).camafy$drivingSpeed()));
                    helper.assertTrue(Math.abs(firstTick[0]) > 60.0 && Math.abs(firstTick[1]) > 60.0,
                            "the network stopped with the motor: " + firstTick[0] + " / " + firstTick[1]);
                    helper.assertTrue(Math.abs(a) < 64.0 && Math.abs(a) > 45.0, "a free wheel's network after 5 s: " + a);
                    helper.assertTrue(Math.abs(b) < Math.abs(a) - 10.0 && Math.abs(b) > 0.0, "the drill didn't slow it more: " + b + " vs " + a);
                })
                .thenSucceed();
    }

    /** Coasting at about 60 RPM, the motor started at 128: it takes over and spins the wheel up to 128. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 500)
    public static void aFasterMotorTakesOverACoastingFlywheel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 3, false);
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
        Line line = line(helper, 4, true);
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
        Line line = line(helper, 5, false);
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

    /** A coasting wheel's spin and drive are saved; broken while it spins, its network stops and nothing else breaks. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 500)
    public static void aCoastingFlywheelIsSavedAndStopsItsNetworkWhenBroken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line line = line(helper, 6, false);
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

    private static Line line(GameTestHelper helper, int lane, boolean load) {
        ServerLevel level = helper.getLevel();
        CreateFlywheels.on(); // config loaded
        int groundTop = level.getMinBuildHeight() + 4;
        BlockPos o = new BlockPos(6000 + lane * 64, groundTop + 1, 6000);
        for (int cx = (o.getX() - 16) >> 4; cx <= (o.getX() + 16) >> 4; cx++) {
            for (int cz = (o.getZ() - 16) >> 4; cz <= (o.getZ() + 16) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-2, -1, -3), o.offset(8, 4, 3))) {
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
        if (load) {
            level.setBlock(o.east(4), AllBlocks.MECHANICAL_DRILL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST),
                    Block.UPDATE_ALL);
        }
        return new Line(motor, flywheel, end);
    }

    private static GameTestSequence whenTicking(GameTestHelper helper, BlockPos o) {
        return helper.startSequence().thenWaitUntil(() -> helper.assertTrue(helper.getLevel().isPositionEntityTicking(o),
                "the lane doesn't tick yet"));
    }

    private static FlywheelSpin wheel(ServerLevel level, Line line) {
        if (level.getBlockEntity(line.flywheel()) instanceof FlywheelSpin spin) return spin;
        throw new IllegalStateException("no flywheel (or Camafy's flywheel mixin didn't apply) at " + line.flywheel());
    }

    private static KineticBlockEntity kinetic(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof KineticBlockEntity k) return k;
        throw new IllegalStateException("no kinetic block at " + pos);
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
