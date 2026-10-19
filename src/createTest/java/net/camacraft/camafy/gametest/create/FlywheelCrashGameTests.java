package net.camacraft.camafy.gametest.create;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.infrastructure.config.AllConfigs;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.camacraft.camafy.mixin.create.RotationPropagatorAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.BeforeBatch;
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
 * The owner's crash (2026-10-15): "I put a bunch of create flywheels in series and rotated them all up to 256, then I
 * deleted my creative motor and they started slowing down then one flywheel broke and the game crashed"
 * ({@code StackOverflowError} in {@code RotationPropagator.propagateNewSource}, recursing on one flywheel). Lines of
 * flywheels whose motor is deleted (not stopped) at 256 RPM, all locked or still spinning up, with machines past the
 * last wheel, at the owner's server top speed of 1024, wheels touching without shafts, and a second motor at a driven
 * wheel's far face. Nothing breaks, Create's propagation is never cut off by the guard, and every block a wheel's far
 * face drives turns at what the wheel hands it. Lanes 40 and up; opt-in: {@code gradlew runGameTestServer -Pcreate}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class FlywheelCrashGameTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLOOR = "create_floor";
    private static final String BATCH = "camafy_create_flywheel_crash";
    private static final String BATCH_1024 = "camafy_create_flywheel_crash_1024";
    private static int TOP_SPEED_BEFORE = 256;

    private FlywheelCrashGameTests() {
    }

    private record Chain(BlockPos motor, BlockPos[] wheels, BlockPos end, int presses) {}

    /** Six wheels locked at 256 under the motor, the motor deleted: they coast on as one, nothing breaks. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aSeriesOfSixWheelsAt256SurvivesTheMotorBeingDeleted(GameTestHelper helper) {
        deletedWhileLocked(helper, chain(helper, 40, 6, 0, false), 256, 400).thenSucceed();
    }

    /** The same line, the motor deleted two seconds in, while the wave is still spinning the far wheels up. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aSeriesStillSpinningUpSurvivesTheMotorBeingDeleted(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 41, 6, 0, false);
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 256))
                .thenIdle(40)
                .thenExecute(() -> {
                    trace.append("at the deletion ").append(detail(level, c));
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    sound(helper, level, c, cuts, true);
                    if (t % 100 == 0 || t <= 80) trace.append("; t").append(t).append(' ').append(detail(level, c));
                    helper.assertTrue(t >= 400, "coasting");
                })
                .thenExecute(() -> {
                    // what the line keeps is the model's business (the fastest wheel spins the others up through a
                    // slipping clutch, overstressed, and may run out before they have caught up; the next takes over):
                    // here every wheel must be either turning with a live source or driving, or cleanly at rest, and
                    // nothing dead with a source (0.1.42's first build left a wheel sourced at 0 that way)
                    double[] spins = spinsOf(level, c);
                    report("six wheels, the motor deleted while the wave spun them up", trace + "; after 20 s " + fmtAll(spins));
                    for (BlockPos w : c.wheels()) {
                        KineticBlockEntity k = kinetic(level, w);
                        helper.assertTrue(!(k.hasSource() && k.getTheoreticalSpeed() == 0.0f), "a wheel sourced at 0: " + detail(level, c));
                        helper.assertTrue(k.getTheoreticalSpeed() != 0.0f || Math.abs(spin(level, w)) < CreateFlywheels.MIN_RPM,
                                "a wheel spinning with nothing turning it: " + detail(level, c));
                    }
                })
                .thenSucceed();
    }

    /** Four wheels and three presses past them, the motor deleted at 256: the presses slow with the wheels and stop. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aSeriesWithPressesPastItSurvivesTheMotorBeingDeleted(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 42, 4, 3, false);
        BlockPos press = c.end().east();
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        long[] stoppedAt = {-1};
        double[] rose = {0.0};
        float[] lastPress = {Float.NaN};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 256))
                .thenWaitUntil(() -> allLocked(helper, level, c, 256))
                .thenIdle(10)
                .thenExecute(() -> {
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    sound(helper, level, c, cuts, true);
                    float p = Math.abs(kinetic(level, press).getSpeed());
                    if (!Float.isNaN(lastPress[0]) && t > 2) rose[0] = Math.max(rose[0], p - lastPress[0]);
                    lastPress[0] = p;
                    if (t % 40 == 0) trace.append(String.format(Locale.ROOT, "t%d press %.0f %s; ", t, p, detail(level, c)));
                    if (p == 0.0f && stoppedAt[0] < 0) stoppedAt[0] = t;
                    helper.assertTrue(stoppedAt[0] >= 0 && t >= stoppedAt[0] + 40, "coasting under three presses");
                })
                .thenExecute(() -> {
                    report("four wheels and three presses, the motor deleted at 256", String.format(Locale.ROOT,
                            "the presses stopped after %.1f s, never sped up by more than %.2f RPM a tick; %s", stoppedAt[0] / 20.0, rose[0], trace));
                    helper.assertTrue(stoppedAt[0] > 40, "the presses stopped with the motor: " + stoppedAt[0] + " ticks");
                    helper.assertTrue(rose[0] <= 0.0, "the presses sped up while the line coasted: " + rose[0]);
                    for (BlockPos w : c.wheels()) helper.assertTrue(Math.abs(spin(level, w)) < CreateFlywheels.MIN_RPM, "a wheel still spins: " + detail(level, c));
                })
                .thenSucceed();
    }

    /** The owner's server has Create's top speed at 1024: the same deletion at 256 there (a batch of its own). */
    @GameTest(template = FLOOR, batch = BATCH_1024, timeoutTicks = 2400)
    public static void aSeriesAtTheOwnersTopSpeedSurvivesTheMotorBeingDeleted(GameTestHelper helper) {
        helper.assertTrue(AllConfigs.server().kinetics.maxRotationSpeed.get() == 1024, "the top speed isn't 1024");
        deletedWhileLocked(helper, chain(helper, 43, 6, 0, false), 256, 400).thenSucceed();
    }

    @BeforeBatch(batch = BATCH_1024)
    public static void topSpeed1024(ServerLevel level) {
        TOP_SPEED_BEFORE = AllConfigs.server().kinetics.maxRotationSpeed.get();
        AllConfigs.server().kinetics.maxRotationSpeed.set(1024);
    }

    @AfterBatch(batch = BATCH_1024)
    public static void topSpeedBack(ServerLevel level) {
        AllConfigs.server().kinetics.maxRotationSpeed.set(TOP_SPEED_BEFORE);
    }

    /** Five wheels touching, no shafts between them: the motor deleted at 256. */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void wheelsTouchingWithoutShaftsSurviveTheMotorBeingDeleted(GameTestHelper helper) {
        deletedWhileLocked(helper, chain(helper, 44, 5, 0, true), 256, 400).thenSucceed();
    }

    /**
     * A second motor at the far face of a driven wheel (motor, shaft, wheel, shaft, motor facing back): slower the same
     * way, the wheel's far face overpowers it (Create's rule); faster, the clutch slips and it drives its own shaft while
     * the wheel keeps its 128; stopped, the far face takes the shaft back; reversed, the clutch slips (0.1.41: Create
     * popped the motor); the first motor deleted, the wheel takes over. No cuts, nothing breaks.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aMotorAtTheFarFaceOfADrivenWheelSlipsOrIsOverpowered(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain c = chain(helper, 45, 1, 0, false);
        BlockPos wheel = c.wheels()[0];
        BlockPos far = c.end();
        BlockPos motor2 = far.east();
        level.setBlock(motor2, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST), Block.UPDATE_ALL);
        speed(level, motor2, 0);
        long cuts = CreateFlywheels.propagationCuts();
        int[] sameWay = {0};
        StringBuilder trace = new StringBuilder();
        whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), 128))
                .thenWaitUntil(() -> allLocked(helper, level, c, 128))
                .thenExecute(() -> {
                    // a motor facing west turns its shaft the other way round for the same value: find the value that turns with the wheel
                    speed(level, motor2, -64);
                    float generated = kinetic(level, motor2).getGeneratedSpeed();
                    sameWay[0] = Math.signum(generated) == Math.signum(kinetic(level, wheel).getSpeed()) ? -1 : 1;
                    speed(level, motor2, 64 * sameWay[0]);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sound(helper, level, c, cuts, false);
                    KineticBlockEntity m = kinetic(level, motor2);
                    trace.append("slower motor: ").append(state(level, wheel, far, motor2));
                    helper.assertTrue(m.hasSource() && Math.abs(kinetic(level, far).getSpeed()) == 128.0f,
                            "the slower motor wasn't overpowered by the far face: " + state(level, wheel, far, motor2) + " TRACE " + trace);
                    speed(level, motor2, 200 * sameWay[0]);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sound(helper, level, c, cuts, false);
                    trace.append("; faster motor: ").append(state(level, wheel, far, motor2));
                    helper.assertTrue(Math.abs(kinetic(level, far).getSpeed()) == 200.0f && Math.abs(kinetic(level, wheel).getSpeed()) == 128.0f,
                            "the faster motor didn't drive its shaft alone with the wheel at 128: " + state(level, wheel, far, motor2));
                    speed(level, motor2, 0);
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    sound(helper, level, c, cuts, false);
                    trace.append("; motor stopped: ").append(state(level, wheel, far, motor2));
                    KineticBlockEntity f = kinetic(level, far);
                    helper.assertTrue(f.hasSource() && f.source.equals(wheel) && Math.abs(f.getSpeed()) == 128.0f,
                            "the far face didn't take its shaft back: " + state(level, wheel, far, motor2));
                    speed(level, motor2, -200 * sameWay[0]);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sound(helper, level, c, cuts, false);
                    trace.append("; motor reversed: ").append(state(level, wheel, far, motor2));
                    helper.assertTrue(level.getBlockState(motor2).is(AllBlocks.CREATIVE_MOTOR.get()), "the reversed motor popped");
                    helper.assertTrue(Math.abs(kinetic(level, far).getSpeed()) == 200.0f && Math.abs(kinetic(level, wheel).getSpeed()) == 128.0f
                                    && Math.signum(kinetic(level, far).getSpeed()) != Math.signum(kinetic(level, wheel).getSpeed()),
                            "the reversed motor didn't drive its shaft the other way with the wheel at 128: " + state(level, wheel, far, motor2));
                    speed(level, motor2, 0);
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    sound(helper, level, c, cuts, false);
                    trace.append("; motor stopped again: ").append(state(level, wheel, far, motor2));
                    KineticBlockEntity f = kinetic(level, far);
                    helper.assertTrue(f.hasSource() && f.source.equals(wheel) && Math.abs(f.getSpeed()) == 128.0f,
                            "the far face didn't take its shaft back after the reversal: " + state(level, wheel, far, motor2));
                    level.destroyBlock(c.motor(), false);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    sound(helper, level, c, cuts, true);
                    trace.append("; first motor deleted: ").append(state(level, wheel, far, motor2));
                    report("a motor at the far face of a driven wheel", trace.toString());
                    FlywheelSpin w = wheel(level, wheel);
                    helper.assertTrue(w.camafy$drivingSpeed() != 0.0f && Math.abs(kinetic(level, far).getSpeed()) == Math.abs(w.camafy$drivingSpeed()),
                            "the wheel didn't take over its far shaft: " + state(level, wheel, far, motor2));
                })
                .thenSucceed();
    }

    // ---- the common run -------------------------------------------------------------------------------------------

    /** The motor at {@code rpm} until every wheel is locked at it, deleted, and the line watched for {@code ticks}. */
    private static GameTestSequence deletedWhileLocked(GameTestHelper helper, Chain c, int rpm, int ticks) {
        ServerLevel level = helper.getLevel();
        long cuts = CreateFlywheels.propagationCuts();
        long[] t0 = {0};
        double[] maxSpread = {0.0};
        StringBuilder trace = new StringBuilder();
        return whenTicking(helper, c.motor())
                .thenExecute(() -> speed(level, c.motor(), rpm))
                .thenWaitUntil(() -> allLocked(helper, level, c, rpm))
                .thenIdle(10)
                .thenExecute(() -> {
                    trace.append("at the deletion ").append(detail(level, c));
                    level.destroyBlock(c.motor(), false);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    sound(helper, level, c, cuts, true);
                    double[] spins = spinsOf(level, c);
                    if (t >= 5) maxSpread[0] = Math.max(maxSpread[0], max(spins) - min(spins));
                    if (t % 100 == 0) trace.append("; t").append(t).append(' ').append(detail(level, c));
                    helper.assertTrue(t >= ticks, "coasting, t" + t + " " + trace);
                })
                .thenExecute(() -> {
                    double[] spins = spinsOf(level, c);
                    report(c.wheels().length + " wheels at " + rpm + ", the motor deleted (top speed "
                            + AllConfigs.server().kinetics.maxRotationSpeed.get() + ")", trace + "; widest spread " + fmt(maxSpread[0]));
                    helper.assertTrue(min(spins) > rpm * 0.8, "the wheels ran down: " + fmtAll(spins));
                    helper.assertTrue(maxSpread[0] <= 4.0, "the wheels didn't coast as one: " + maxSpread[0] + " RPM apart");
                });
    }

    /**
     * Every tick: no block of the line broke (the motor is gone when {@code motorGone}), the guard cut nothing off, every
     * block a driven wheel's far face drives turns at what the wheel hands it, and some wheel drives the line while any
     * of them spins.
     */
    private static void sound(GameTestHelper helper, ServerLevel level, Chain c, long cutsBefore, boolean motorGone) {
        intact(helper, level, c, motorGone);
        if (CreateFlywheels.propagationCuts() != cutsBefore) helper.fail("the propagation guard cut a loop off: " + CreateFlywheels.lastPropagationCut());
        String off = inconsistencies(level, c);
        if (!off.isEmpty()) helper.fail("a far side doesn't turn at what its wheel hands it:" + off + " " + detail(level, c));
        if (!motorGone) return;
        boolean spinning = false, driving = false;
        for (BlockPos w : c.wheels()) {
            FlywheelSpin f = wheel(level, w);
            if (Math.abs(f.camafy$spin()) >= CreateFlywheels.MIN_RPM) spinning = true;
            if (f.camafy$drivingSpeed() != 0.0f) driving = true;
        }
        if (spinning && !driving) helper.fail("no wheel drives the line: " + detail(level, c));
    }

    private static String inconsistencies(ServerLevel level, Chain c) {
        StringBuilder s = new StringBuilder();
        for (BlockPos w : c.wheels()) {
            KineticBlockEntity k = kinetic(level, w);
            if (!k.hasSource()) continue;
            for (KineticBlockEntity n : RotationPropagatorAccessor.camafy$connectedNeighbours(k)) {
                if (!n.hasSource() || !n.source.equals(w)) continue;
                float expected = RotationPropagatorAccessor.camafy$conveyed(k, n);
                if (expected != n.getTheoreticalSpeed()) {
                    s.append(' ').append(n.getBlockPos().toShortString()).append(" turns ").append(n.getTheoreticalSpeed())
                            .append(" but its wheel hands it ").append(expected);
                }
            }
        }
        return s.toString();
    }

    private static void allLocked(GameTestHelper helper, ServerLevel level, Chain c, int rpm) {
        intact(helper, level, c, false);
        for (BlockPos w : c.wheels()) {
            FlywheelSpin f = wheel(level, w);
            helper.assertTrue(f.camafy$locked() && Math.abs(f.camafy$spin()) >= rpm - 0.1, "spinning up at t" + level.getGameTime() + ": " + detail(level, c));
        }
    }

    private static String state(ServerLevel level, BlockPos wheel, BlockPos far, BlockPos motor2) {
        KineticBlockEntity w = kinetic(level, wheel), f = kinetic(level, far), m = kinetic(level, motor2);
        FlywheelSpin s = wheel(level, wheel);
        return String.format(Locale.ROOT, "wheel %.0f%s (spin %.1f, out %.0f, driving %.0f), far shaft %.0f%s, motor2 %.0f%s generating %.0f",
                w.getSpeed(), w.hasSource() ? " from " + w.source.toShortString() : " no source", s.camafy$spin(), s.camafy$outSpeed(),
                s.camafy$drivingSpeed(), f.getSpeed(), f.hasSource() ? " from " + f.source.toShortString() : " no source",
                m.getSpeed(), m.hasSource() ? " from " + m.source.toShortString() : " no source", m.getGeneratedSpeed());
    }

    // ---- rigs ----------------------------------------------------------------------------------------------------

    /**
     * Motor, shaft, then {@code n} times flywheel and shaft ({@code touching}: the wheels side by side with one shaft at
     * the end), then {@code presses} mechanical presses, along +x.
     */
    private static Chain chain(GameTestHelper helper, int lane, int n, int presses, boolean touching) {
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
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-2, -1, -3), o.offset(24, 4, 3))) {
            level.setBlock(pos, pos.getY() == o.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        level.setBlock(o, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), Block.UPDATE_ALL);
        speed(level, o, 0);
        level.setBlock(o.east(), AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        BlockPos[] wheels = new BlockPos[n];
        BlockPos end = o.east();
        for (int i = 0; i < n; i++) {
            wheels[i] = touching ? o.east(2 + i) : o.east(2 + 2 * i);
            level.setBlock(wheels[i], AllBlocks.FLYWHEEL.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
            if (!touching || i == n - 1) {
                end = wheels[i].east();
                level.setBlock(end, AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
            }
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

    /** Each wheel: spin, L locked, D driving (its speed), S has a source, its far speed, its network speed. */
    private static String detail(ServerLevel level, Chain c) {
        StringBuilder out = new StringBuilder("[");
        for (BlockPos w : c.wheels()) {
            FlywheelSpin f = wheel(level, w);
            KineticBlockEntity k = kinetic(level, w);
            out.append(String.format(Locale.ROOT, "%.1f%s%s%s o%.0f n%.0f, ", f.camafy$spin(), f.camafy$locked() ? "L" : "",
                    f.camafy$drivingSpeed() != 0.0f ? "D" + f.camafy$drivingSpeed() : "", k.hasSource() ? "S" : "", f.camafy$outSpeed(),
                    k.getTheoreticalSpeed()));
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
