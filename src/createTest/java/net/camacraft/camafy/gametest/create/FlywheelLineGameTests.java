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

import java.util.Arrays;
import java.util.Locale;

/**
 * Lines of Camafy's real flywheels on one Create network (the owner, 2026-10-12: "if I connect a bunch of flywheels
 * together in series, as they start losing power, the percentages start going all over the place crazy and then all of a
 * sudden multiple of the flywheels break"), spinning up as a wave, and a server whose top speed is 1024 RPM. A creative
 * motor turns a line east: motor, shaft, then flywheel and shaft four times, then machines. Lanes of their own, far
 * from the plots. Opt-in: {@code gradlew runGameTestServer -Pcreate}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public final class FlywheelLineGameTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLOOR = "create_floor";
    private static final String BATCH = "camafy_create_flywheel_line";
    /** {@code flywheelFarSideFollowsWheel} forced off (a batch of its own: a batch's tests run together). */
    private static final String BATCH_OFF = "camafy_create_flywheel_far_off";

    private FlywheelLineGameTests() {
    }

    private record Chain(BlockPos motor, BlockPos[] wheels, BlockPos end, int presses) {}

    /**
     * Four wheels on one line at 128 RPM, the motor stopped: nothing breaks, the overstress never flickers, the wheels
     * turn as one (all at the same spin) and pool their energy: with two presses (16 SU per RPM) the line coasts about
     * 7 s (one wheel alone: 2 s); with nine (72, more than one wheel's torque of 64) it still drives them (four wheels'
     * capacity) and stops in under 2 s; free, it loses about 21 RPM in 10 s like one wheel.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aLineOfFourFlywheelsCoastsAsOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain[] lines = {chain(helper, 24, 4, 0), chain(helper, 25, 4, 2), chain(helper, 26, 4, 9)};
        double[] expectedStop = {Double.NaN, 128.0 * 1.0 / (16.0 + 4 * CreateFlywheels.friction()),
                128.0 * 1.0 / (72.0 + 4 * CreateFlywheels.friction())};
        int[] toggles = new int[lines.length];
        boolean[] lastOver = new boolean[lines.length];
        int[] maxFlicker = new int[lines.length];
        double[] maxSpread = new double[lines.length];
        long[] stoppedAt = new long[lines.length];
        double[] freeAt10 = {Double.NaN};
        long[] t0 = {0};
        StringBuilder trace = new StringBuilder();
        StringBuilder events = new StringBuilder();
        whenTicking(helper, lines[0].motor())
                .thenExecute(() -> {
                    for (Chain c : lines) speed(level, c.motor(), 128);
                })
                .thenWaitUntil(() -> {
                    for (Chain c : lines) {
                        intact(helper, level, c);
                        for (BlockPos w : c.wheels()) {
                            helper.assertTrue(Math.abs(spin(level, w)) >= 127.9, "spinning up: " + spins(level, c));
                        }
                    }
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    for (Chain c : lines) speed(level, c.motor(), 0);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    long t = level.getGameTime() - t0[0];
                    for (int i = 0; i < lines.length; i++) {
                        Chain c = lines[i];
                        intact(helper, level, c);
                        boolean over = kinetic(level, c.end()).isOverStressed();
                        if (t > 0 && over != lastOver[i]) {
                            toggles[i]++;
                            if (events.length() < 4000) events.append(" | line ").append(i).append(" t").append(t).append(over ? " over " : " ok ")
                                    .append(detail(level, c));
                        }
                        lastOver[i] = over;
                        for (BlockPos w : c.wheels()) maxFlicker[i] = Math.max(maxFlicker[i], kinetic(level, w).getFlickerScore());
                        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
                        for (BlockPos w : c.wheels()) {
                            lo = Math.min(lo, Math.abs(spin(level, w)));
                            hi = Math.max(hi, Math.abs(spin(level, w)));
                        }
                        if (t >= 40 && stoppedAt[i] == 0 && hi - lo > maxSpread[i]) {
                            maxSpread[i] = hi - lo;
                            if (hi - lo > 2.0 && events.length() < 4000) events.append(" | spread line ").append(i).append(" t").append(t)
                                    .append(' ').append(detail(level, c));
                        }
                        if (stoppedAt[i] == 0 && hi < CreateFlywheels.MIN_RPM) stoppedAt[i] = t;
                    }
                    if (t % 20 == 0 && t <= 200) trace.append("t=").append(t / 20).append("s ").append(detail(level, lines[1])).append("; ");
                    if (t == 200) freeAt10[0] = spin(level, lines[0].wheels()[0]);
                    helper.assertTrue(t >= 200 && stoppedAt[1] != 0 && stoppedAt[2] != 0, "coasting");
                })
                .thenExecute(() -> {
                    report("a line of four flywheels coasting from 128 RPM", String.format(Locale.ROOT,
                            "two presses stopped after %.2f s (expected %.2f), nine after %.2f s (expected %.2f); free after 10 s %.1f RPM; "
                                    + "overstress changes %s; most flicker %s; widest spread between the wheels %s RPM; %s",
                            stoppedAt[1] / 20.0, expectedStop[1], stoppedAt[2] / 20.0, expectedStop[2], freeAt10[0],
                            Arrays.toString(toggles), Arrays.toString(maxFlicker), fmtAll(maxSpread), trace) + " EVENTS" + events);
                    for (int i = 0; i < lines.length; i++) {
                        helper.assertTrue(toggles[i] <= 1, "the overstress flickered on line " + i + ": " + toggles[i] + " changes");
                        // a wheel that ticks before the driving one reads its spin a tick late: up to 3.7 RPM under nine presses
                        helper.assertTrue(maxSpread[i] <= 4.0, "the wheels of line " + i + " didn't turn as one: " + maxSpread[i] + " RPM apart");
                        helper.assertTrue(maxFlicker[i] < 64, "Create's flicker score of a wheel of line " + i + " reached " + maxFlicker[i]);
                    }
                    helper.assertTrue(freeAt10[0] > 100.0 && freeAt10[0] < 112.0, "the free line after 10 s: " + freeAt10[0]);
                    for (int i = 1; i < lines.length; i++) {
                        double s = stoppedAt[i] / 20.0;
                        helper.assertTrue(Math.abs(s - expectedStop[i]) <= 0.25 * expectedStop[i] + 0.2,
                                "line " + i + " stopped after " + s + " s, expected " + expectedStop[i]);
                    }
                })
                .thenSucceed();
    }

    /**
     * Four wheels on one line, a motor started at 128 RPM: they spin up as a wave (each behind the one before it), the
     * line draws far more stress than one wheel would, and they end up locked together at the motor's speed.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aLineOfFlywheelsSpinsUpAsAWave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain line = chain(helper, 27, 4, 0);
        double[][] at = new double[3][];
        double[] endAt = new double[3];
        float[] endFirstTick = {Float.NaN};
        double[] endAhead = {0.0};
        double[] peakImpact = {0.0};
        long[] t0 = {0};
        whenTicking(helper, line.motor())
                .thenExecute(() -> {
                    speed(level, line.motor(), 128);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    intact(helper, level, line);
                    long t = level.getGameTime() - t0[0];
                    double sum = 0.0;
                    for (BlockPos w : line.wheels()) sum += Math.max(0.0, wheel(level, w).camafy$impact());
                    peakImpact[0] = Math.max(peakImpact[0], sum);
                    if (t == 10) at[0] = spinsOf(level, line);
                    if (t == 20) at[1] = spinsOf(level, line);
                    if (t == 40) at[2] = spinsOf(level, line);
                    float end = Math.abs(kinetic(level, line.end()).getSpeed());
                    if (t == 1) endFirstTick[0] = end;
                    if (t == 10) endAt[0] = end;
                    if (t == 20) endAt[1] = end;
                    if (t == 40) endAt[2] = end;
                    endAhead[0] = Math.max(endAhead[0], end - Math.abs(spin(level, line.wheels()[3])));
                    boolean all = t > 40;
                    for (BlockPos w : line.wheels()) all &= wheel(level, w).camafy$locked();
                    helper.assertTrue(all, "spinning up: " + spins(level, line));
                })
                .thenExecute(() -> {
                    long took = level.getGameTime() - t0[0];
                    report("a line of four flywheels spun up to 128 RPM", String.format(Locale.ROOT,
                            "after 0.5 s %s, 1 s %s, 2 s %s; all locked after %.1f s; peak stress impact of the wheels %.0f SU/RPM; "
                                    + "end shaft past the last wheel: a tick after the motor started %.0f, then %s, at most %.1f RPM ahead of it",
                            fmtAll(at[0]), fmtAll(at[1]), fmtAll(at[2]), took / 20.0, peakImpact[0], endFirstTick[0], fmtAll(endAt),
                            endAhead[0]));
                    helper.assertTrue(endFirstTick[0] == 0.0f, "the end shaft turned at once: " + endFirstTick[0]);
                    helper.assertTrue(endAhead[0] <= 1.5, "the end shaft ran ahead of the last wheel by " + endAhead[0]);
                    helper.assertTrue(Math.abs(endAt[2] - at[2][3]) <= Math.max(2.0, 0.12 * at[2][3]),
                            "the end shaft doesn't follow the last wheel: " + endAt[2] + " vs " + at[2][3]);
                    for (double[] s : at) {
                        for (int i = 1; i < s.length; i++) {
                            helper.assertTrue(s[i] < s[i - 1], "wheel " + i + " isn't behind the one before it: " + fmtAll(s));
                        }
                    }
                    helper.assertTrue(at[2][3] < 0.8 * at[2][0], "no wave: " + fmtAll(at[2]));
                    helper.assertTrue(peakImpact[0] > 1.5 * CreateFlywheels.torque(), "the line drew no more than one wheel: " + peakImpact[0]);
                    for (BlockPos w : line.wheels()) {
                        helper.assertTrue(Math.abs(spin(level, w) - 128.0) < 0.01, "not at the motor's speed: " + spins(level, line));
                    }
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    /**
     * The owner's server at 1024 RPM top speed (Create's {@code maxRotationSpeed}; a creative motor stops at 256, so the
     * wheel is set spinning at 1024 and left to drive its line): a wheel at 1024 holds its top energy, at 512 a quarter of
     * it (the readout said 100% until 256); at 1024 it drives its line and nothing breaks.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 600)
    public static void aServerTopSpeedOf1024IsTheFlywheelsTopEnergy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int rotation = AllConfigs.server().kinetics.maxRotationSpeed.get();
        AllConfigs.server().kinetics.maxRotationSpeed.set(1024);
        Chain line = chain(helper, 28, 1, 0);
        double[] shares = {CreateFlywheels.storedShare(1024), CreateFlywheels.storedShare(512), CreateFlywheels.storedShare(256)};
        whenTicking(helper, line.motor())
                .thenExecute(() -> wheel(level, line.wheels()[0]).camafy$setSpin(1024.0))
                .thenIdle(20)
                .thenExecute(() -> {
                    intact(helper, level, line);
                    double after = spin(level, line.wheels()[0]);
                    float end = kinetic(level, line.end()).getSpeed();
                    AllConfigs.server().kinetics.maxRotationSpeed.set(rotation);
                    report("a top speed of 1024 RPM", String.format(Locale.ROOT,
                            "share of top energy at 1024 / 512 / 256 RPM: %.3f / %.3f / %.4f; set spinning at 1024, 1 s later %.1f "
                                    + "(end shaft %.0f)", shares[0], shares[1], shares[2], after, end));
                    helper.assertTrue(Math.abs(shares[0] - 1.0) < 1e-6 && Math.abs(shares[1] - 0.25) < 1e-6
                            && Math.abs(shares[2] - 0.0625) < 1e-6, "shares " + fmtAll(shares));
                    helper.assertTrue(after > 1000.0 && Math.abs(end) > 1000.0f, "it didn't drive on at 1024: " + after + ", end " + end);
                    wheel(level, line.wheels()[0]).camafy$setSpin(0.0);
                })
                .thenSucceed();
    }

    /**
     * The owner (2026-10-13): "if I have an input source at the start and an output at the end, if I power the input,
     * even though it takes a bit for the final flywheel to start spinning, everything else at the end on the output spins
     * immediately ... nothing on the output spins until the flywheel at the end actually starts spinning, and it should go
     * with that flywheel's speed." Motor, shaft, flywheel, shaft, a press: the motor started at 128, the shaft before the
     * wheel turns at once and the press stands still, then rises with the wheel (never ahead of it) to 128; the motor
     * stopped, the press slows with the coasting wheel to a stop. Nothing breaks; Create's flicker score stays low.
     */
    @GameTest(template = FLOOR, batch = BATCH, timeoutTicks = 2400)
    public static void aMachinePastAFlywheelTurnsWithTheWheel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain line = chain(helper, 29, 1, 1);
        BlockPos press = line.end().east();
        BlockPos near = line.motor().east();
        BlockPos wheel = line.wheels()[0];
        float[] firstTick = new float[2];
        double[] wheelFirstTick = {Double.NaN};
        long[] t0 = {0};
        long[] firstMoved = {-1};
        long[] full = {-1};
        double[] worst = {0.0};
        double[] ahead = {0.0};
        int[] maxFlicker = {0};
        double[] samples = new double[5];
        StringBuilder down = new StringBuilder();
        long[] stopAt = {0};
        long[] stoppedAt = {-1};
        double[] rose = {0.0};
        float[] lastDown = {Float.NaN};
        whenTicking(helper, line.motor())
                .thenExecute(() -> {
                    speed(level, line.motor(), 128);
                    t0[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    intact(helper, level, line);
                    long t = level.getGameTime() - t0[0];
                    float p = Math.abs(kinetic(level, press).getSpeed());
                    double s = Math.abs(spin(level, wheel));
                    if (t == 1) {
                        firstTick[0] = Math.abs(kinetic(level, near).getSpeed());
                        firstTick[1] = p;
                        wheelFirstTick[0] = s;
                    }
                    if (p > 0.0f && firstMoved[0] < 0) firstMoved[0] = t;
                    if (p > 0.0f) {
                        ahead[0] = Math.max(ahead[0], p - s);
                        worst[0] = Math.max(worst[0], Math.abs(p - s) - Math.max(2.0, 0.12 * s));
                    }
                    int[] at = {10, 20, 40, 80, 160};
                    for (int i = 0; i < at.length; i++) if (t == at[i]) samples[i] = p;
                    for (BlockPos b : new BlockPos[]{press, line.end(), wheel, near}) {
                        maxFlicker[0] = Math.max(maxFlicker[0], kinetic(level, b).getFlickerScore());
                    }
                    if (p == 128.0f && full[0] < 0) full[0] = t;
                    helper.assertTrue(full[0] >= 0 && t >= 160, "spinning up: wheel " + fmt(s) + ", press " + p);
                })
                .thenExecute(() -> {
                    speed(level, line.motor(), 0);
                    stopAt[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> {
                    intact(helper, level, line);
                    long t = level.getGameTime() - stopAt[0];
                    float p = Math.abs(kinetic(level, press).getSpeed());
                    double s = Math.abs(spin(level, wheel));
                    if (!Float.isNaN(lastDown[0])) rose[0] = Math.max(rose[0], p - lastDown[0]);
                    lastDown[0] = p;
                    if (p > 0.0f) worst[0] = Math.max(worst[0], Math.abs(p - s) - Math.max(2.0, 0.12 * s));
                    for (BlockPos b : new BlockPos[]{press, line.end(), wheel, near}) {
                        maxFlicker[0] = Math.max(maxFlicker[0], kinetic(level, b).getFlickerScore());
                    }
                    if (t % 20 == 0) down.append(String.format(Locale.ROOT, "%.0f/%.0f ", s, p));
                    if (p == 0.0f && stoppedAt[0] < 0) stoppedAt[0] = t;
                    helper.assertTrue(stoppedAt[0] >= 0, "coasting: wheel " + fmt(s) + ", press " + p);
                })
                .thenExecute(() -> {
                    report("a press past a flywheel, motor at 128 then stopped", String.format(Locale.ROOT,
                            "a tick after the motor started: shaft before the wheel %.0f, press %.0f (wheel %.1f); the press first turned after "
                                    + "%d ticks, at 0.5/1/2/4/8 s %s RPM, at 128 after %.1f s, never more than %.1f RPM ahead of the wheel; "
                                    + "the motor stopped: wheel/press each second %s, the press stopped after %.1f s, rose by %.1f at most; "
                                    + "worst off the wheel beyond the band %.1f; highest flicker score %d",
                            firstTick[0], firstTick[1], wheelFirstTick[0], firstMoved[0], fmtAll(samples), full[0] / 20.0, ahead[0], down,
                            stoppedAt[0] / 20.0, rose[0], worst[0], maxFlicker[0]));
                    helper.assertTrue(firstTick[0] == 128.0f, "the shaft before the wheel didn't turn at once: " + firstTick[0]);
                    // the wheel itself is at about 6 RPM after its first tick: the press no faster than that
                    helper.assertTrue(firstTick[1] <= wheelFirstTick[0] + 0.5 && firstTick[1] < 10.0f,
                            "the press turned at once: " + firstTick[1] + " (wheel " + wheelFirstTick[0] + ")");
                    helper.assertTrue(ahead[0] <= 1.5, "the press ran ahead of the wheel by " + ahead[0]);
                    helper.assertTrue(worst[0] <= 0.0, "the press didn't follow the wheel: " + worst[0] + " RPM beyond the band");
                    helper.assertTrue(samples[1] > 0.0 && samples[1] < 120.0, "the press at 1 s: " + samples[1]);
                    helper.assertTrue(rose[0] <= 0.0, "the press sped up while coasting: " + rose[0]);
                    helper.assertTrue(stoppedAt[0] > 20, "the press stopped with the motor: " + stoppedAt[0] + " ticks");
                    helper.assertTrue(maxFlicker[0] < 64, "Create's flicker score reached " + maxFlicker[0]);
                })
                .thenSucceed();
    }

    /** Switched off ({@code flywheelFarSideFollowsWheel}): the press past the wheel turns at the motor's speed at once. */
    @GameTest(template = FLOOR, batch = BATCH_OFF, timeoutTicks = 400)
    public static void aMachinePastAFlywheelTurnsAtOnceWhenSwitchedOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Chain line = chain(helper, 30, 1, 1);
        BlockPos press = line.end().east();
        float[] firstTick = {Float.NaN};
        whenTicking(helper, line.motor())
                .thenExecute(() -> speed(level, line.motor(), 128))
                .thenIdle(1)
                .thenExecute(() -> firstTick[0] = Math.abs(kinetic(level, press).getSpeed()))
                .thenWaitUntil(() -> helper.assertTrue(wheel(level, line.wheels()[0]).camafy$locked(), "spinning up"))
                .thenExecute(() -> {
                    report("a press past a flywheel, far side switched off", "a tick after the motor started the press turned at "
                            + firstTick[0] + " RPM");
                    helper.assertTrue(firstTick[0] == 128.0f, "switched off, the press didn't turn at once: " + firstTick[0]);
                    speed(level, line.motor(), 0);
                })
                .thenSucceed();
    }

    @BeforeBatch(batch = BATCH_OFF)
    public static void farSideOff(ServerLevel level) {
        CreateFlywheels.forceFarSide(false);
    }

    @AfterBatch(batch = BATCH_OFF)
    public static void farSideBack(ServerLevel level) {
        CreateFlywheels.forceFarSide(null);
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    // ---- rigs ----------------------------------------------------------------------------------------------------

    /** Motor, shaft, then {@code n} times flywheel and shaft, then {@code presses} mechanical presses, along +x. */
    private static Chain chain(GameTestHelper helper, int lane, int n, int presses) {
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
            wheels[i] = o.east(2 + 2 * i);
            level.setBlock(wheels[i], AllBlocks.FLYWHEEL.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
            end = o.east(3 + 2 * i);
            level.setBlock(end, AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL);
        }
        for (int i = 0; i < presses; i++) {
            level.setBlock(end.east(1 + i), AllBlocks.MECHANICAL_PRESS.getDefaultState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), Block.UPDATE_ALL);
        }
        return new Chain(o, wheels, end, presses);
    }

    private static void intact(GameTestHelper helper, ServerLevel level, Chain c) {
        StringBuilder broken = new StringBuilder();
        if (!level.getBlockState(c.motor()).is(AllBlocks.CREATIVE_MOTOR.get())) broken.append(" motor");
        for (int i = 0; i < c.wheels().length; i++) {
            if (!level.getBlockState(c.wheels()[i]).is(AllBlocks.FLYWHEEL.get())) broken.append(" wheel").append(i);
            if (!level.getBlockState(c.wheels()[i].east()).is(AllBlocks.SHAFT.get())) broken.append(" shaft").append(i);
        }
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

    private static String spins(ServerLevel level, Chain c) {
        return fmtAll(spinsOf(level, c)) + (kinetic(level, c.end()).isOverStressed() ? " overstressed" : "");
    }

    /** Each wheel: spin, L locked, D driving (its speed), S has a source, its stress impact, its network speed. */
    private static String detail(ServerLevel level, Chain c) {
        StringBuilder out = new StringBuilder("[");
        for (BlockPos w : c.wheels()) {
            FlywheelSpin f = wheel(level, w);
            KineticBlockEntity k = kinetic(level, w);
            out.append(String.format(Locale.ROOT, "%.1f%s%s%s i%.1f n%.0f, ", f.camafy$spin(), f.camafy$locked() ? "L" : "",
                    f.camafy$drivingSpeed() != 0.0f ? "D" + f.camafy$drivingSpeed() : "", k.hasSource() ? "S" : "", f.camafy$impact(),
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
