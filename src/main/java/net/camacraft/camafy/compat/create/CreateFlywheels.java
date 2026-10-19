package net.camacraft.camafy.compat.create;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Create's flywheel as a real flywheel ({@code create.flywheelsStoreEnergy} in {@code camafy-common.toml}; Create 6.0.x
 * only, {@code mixin.create.FlywheelBlockEntityMixin} and {@code RotationPropagatorFlywheelMixin}).
 *
 * <p><b>The owner's report.</b> "When spun, it visually spins up to speed and then when the rotational source is taken
 * away, it keeps visually spinning, but it doesn't actually act like its own rotational force and send out its own
 * rotational energy. The flywheel should send out rotational power based on how fast it's spinning visually, and as it
 * slows down, the rpm it sends out slows too." In Create 6 a flywheel is a plain kinetic block: its wheel's spin is
 * only drawn (a chase of its shaft's speed, on the client).</p>
 *
 * <p><b>The model.</b> Each flywheel keeps its own spin {@code w} (RPM, signed) on the server and stores
 * {@code E = 1/2 I w^2} ({@code I} from {@code flywheelStoredEnergy}, the energy at 256 RPM, in stress-unit seconds). Create's
 * stress units are power (a machine's stress impact, SU per RPM, is its torque; times the speed, its draw), so:
 * <ul>
 *   <li><b>Driven</b> (another source turns its network): the shaft takes the wheel up to the network's speed as hard as
 *   the network can spare, at most {@code flywheelTorque} (SU per RPM): while it spins up it loads the network with that
 *   (a stressometer shows it; a weak motor takes longer), turning with its shaft it costs only its bearing's friction.
 *   Driven slower than it spins (same way round), it gives its surplus to the network (a negative stress impact of
 *   {@code flywheelTorque}: capacity for the other machines) while it slows to the network's speed: it never overstresses
 *   or speeds up the motor. Driven the other way, it is braked and spun up the other way, loading the network meanwhile.
 *   An overstressed network doesn't turn its shaft: the wheel freewheels.</li>
 *   <li><b>Coasting</b> (nothing else turns its network): it is the network's source, at its own speed, with a capacity of
 *   {@code flywheelTorque} SU per RPM. Every machine on the network draws on it ({@code dw/dt = -(their impact + friction)
 *   / I}, i.e. the energy goes as fast as the network's stress, SU, uses it), so the more stress the faster it slows, and
 *   the network's speed follows it down; on its own it coasts to a stop over {@code flywheelCoastSeconds} from 256 RPM. A
 *   network heavier than its capacity overstresses (Create stops its machines): the wheel runs down against it at its
 *   full torque. Its network is retuned in steps of an RPM (or 4%), each machine's speed
 *   scaled (no stop and restart, so nothing flickers); a source on the network that would turn faster takes over (an
 *   overrunning clutch).</li>
 *   <li><b>A source attached while it coasts</b> (same way round): the faster of the two drives, Create's own rule; a motor
 *   slower than the wheel is overrun until the wheel has slowed to it, then takes over. The other way round, Create would
 *   pop a block (a speed conflict); a coasting flywheel yields instead and is braked as above.</li>
 *   <li><b>A source taken away</b>: the wheel takes over at once (in the same call that took the source away), so no
 *   machine on it sees a tick at rest (a bearing would set its contraption down). A source that only changes its speed
 *   (Create detaches it and attaches it again) keeps driving: the wheel follows it ({@link #sourceRemoved}).</li>
 *   <li>Two flywheels: the faster drives, the slower is spun up by it (both converge). Broken while spinning: its energy is
 *   lost with it. Saved and loaded with its spin; nothing runs while its chunk is unloaded.</li>
 *   <li><b>A line of flywheels</b> (0.1.38) on one network is one body once they turn together (locked): the
 *   wheel that drives the network drains all their energy by the network's stress, its capacity is theirs together,
 *   and they stop together. Being spun up, each wheel loads the network by its slip against the shaft (up to its
 *   torque) but speeds up no faster than the wheel before it lets it ({@code flywheelLagSeconds}): a wave, then all
 *   locked. Before, every other wheel was braked to the network on its own, and the overstress a take caused flickered
 *   every tick until Create's flicker score broke blocks.</li>
 *   <li>The readout's top energy is the energy at the server's top speed (Create's {@code maxRotationSpeed}).</li>
 *   <li><b>Its far side</b> (0.1.39, {@code flywheelFarSideFollowsWheel}): driven, a wheel is the speed source of
 *   everything past it (a slipping clutch): still while the wheel is, rising and slowing with its spin, while its near
 *   side drives it.</li>
 * </ul>
 * The client draws the wheel at its synced spin (extrapolated between updates). Switching it off leaves every flywheel a
 * plain Create flywheel again (its spin is forgotten, a coasting one stops driving its network).</p>
 */
public final class CreateFlywheels {

    /** Below this (RPM) a free flywheel has stopped. */
    public static final double MIN_RPM = 1.0;
    /**
     * Create's default top speed (RPM): what {@code flywheelStoredEnergy} is given at (a wheel's inertia, whatever the
     * server's limit). The readout's "top energy" is the energy at the server's limit ({@link #topRpm}).
     */
    public static final double TOP_RPM = 256.0;
    /** A wheel within this share of what it follows (or {@link #LOCK_RPM}) turns with it, locked (see {@link #locks}). */
    public static final double LOCK_SHARE = 0.0025;
    public static final double LOCK_RPM = 0.1;
    /** A locked wheel stays locked while within this share of what it follows (or {@link #UNLOCK_RPM}). */
    public static final double UNLOCK_SHARE = 0.01;
    public static final double UNLOCK_RPM = 0.5;

    /** The least step (RPM) a coasting flywheel retunes its network by, and the share of its speed it may lag first. */
    public static final double STEP_RPM = 1.0;
    public static final double STEP_SHARE = 0.04;
    /** Ticks between two retunings of a coasting flywheel's network at most. */
    public static final int STEP_TICKS = 4;
    /** ... unless its network lags its spin by this share: retuned at once. */
    public static final double LAG_SHARE = 0.1;
    /** Ticks between two re-propagations, when a network can't be retuned by scaling (a speed controller on it). */
    public static final int REPROPAGATE_TICKS = 40;

    private static final String FORCED = System.getProperty("camafy.flywheelsStoreEnergy");

    /** Flywheels that lost their driving source while spinning, to take over at the end of Create's removal. */
    private static final Set<BlockEntity> PENDING = Collections.newSetFromMap(new WeakHashMap<>());
    private static boolean takingOver;

    private CreateFlywheels() {
    }

    /** Whether flywheels store energy (the config switch, or {@code -Dcamafy.flywheelsStoreEnergy}). */
    public static boolean on() {
        if (FORCED != null && !FORCED.isBlank()) return Boolean.parseBoolean(FORCED.trim());
        return CamafyConfig.createFlywheelsStoreEnergy();
    }

    /** {@code I}: stress-unit seconds per RPM squared, from the energy stored at {@value #TOP_RPM} RPM. */
    public static double inertia() {
        return 2.0 * CamafyConfig.createFlywheelEnergy() / (TOP_RPM * TOP_RPM);
    }

    /** The most torque (SU per RPM) a flywheel takes from or gives to its shaft, and its capacity as a source. */
    public static double torque() {
        return CamafyConfig.createFlywheelTorque();
    }

    /** Its bearing's friction (SU per RPM): what stops it from 256 RPM in {@code flywheelCoastSeconds} on its own. */
    public static double friction() {
        return inertia() * TOP_RPM / Math.max(1.0, CamafyConfig.createFlywheelCoastSeconds());
    }

    /**
     * The coupling (SU per RPM of torque per RPM it is behind or ahead): a wheel takes, or gives, torque in proportion to
     * its slip against what drives it, so it lags by {@code flywheelLagSeconds} as a time constant.
     */
    public static double coupling() {
        return inertia() / Math.max(0.05, CamafyConfig.createFlywheelLagSeconds());
    }

    private static final String FORCED_FAR_SIDE = System.getProperty("camafy.flywheelFarSideFollowsWheel");
    /** Game tests: forces {@link #farSideFollows} on or off (null: the config). */
    private static volatile Boolean farSideOverride;

    /**
     * Whether what a driven flywheel drives (its far side) turns at the wheel's own speed ({@code
     * create.flywheelFarSideFollowsWheel}, or {@code -Dcamafy.flywheelFarSideFollowsWheel}): the wheel is then the speed
     * source of its far side (Create's speed handed from it to its far neighbours, and back, is scaled by its own speed
     * over its shaft's), while its near side drives it ({@code mixin.create.RotationPropagatorFlywheelMixin}).
     */
    public static boolean farSideFollows() {
        if (!on()) return false;
        Boolean forced = farSideOverride;
        if (forced != null) return forced;
        if (FORCED_FAR_SIDE != null && !FORCED_FAR_SIDE.isBlank()) return Boolean.parseBoolean(FORCED_FAR_SIDE.trim());
        return CamafyConfig.createFlywheelFarSideFollowsWheel();
    }

    /** Game tests only: {@link #farSideFollows} forced on or off, or back to the config ({@code null}). */
    public static void forceFarSide(Boolean on) {
        farSideOverride = on;
    }

    /** Whether spinning a wheel up may overstress its network ({@code create.flywheelSpinUpOverstresses}). */
    public static boolean spinUpOverstresses() {
        return CamafyConfig.createFlywheelSpinUpOverstresses();
    }

    /**
     * The server's top speed (Create's {@code maxRotationSpeed}, RPM; 256 when it can't be read): no wheel spins faster,
     * and a wheel spinning at it is at its top energy.
     */
    public static double topRpm() {
        try {
            double top = com.simibubi.create.infrastructure.config.AllConfigs.server().kinetics.maxRotationSpeed.get();
            return top >= 1.0 ? top : TOP_RPM;
        } catch (RuntimeException | LinkageError e) {
            return TOP_RPM;
        }
    }

    /** The share (0 to 1) of its top energy a wheel spinning at {@code rpm} holds: energy goes with the square of the spin. */
    public static double storedShare(double rpm) {
        double top = topRpm();
        return Math.min(1.0, (rpm * rpm) / (top * top));
    }

    /** {@code rpm} held to the server's top speed. */
    public static double clampToTop(double rpm) {
        double top = topRpm();
        return Math.max(-top, Math.min(top, rpm));
    }

    /**
     * Whether a wheel spinning at {@code w} turns with what it follows ({@code target}, RPM): close enough to lock, or,
     * already {@code locked}, not yet far enough to slip again (a motor nudged by an RPM keeps its wheels locked).
     */
    public static boolean locks(double w, double target, boolean locked) {
        if (target == 0.0 || Math.signum(w) != Math.signum(target)) return false;
        double off = Math.abs(w - target);
        double a = Math.abs(target);
        return off <= Math.max(LOCK_RPM, LOCK_SHARE * a) || locked && off <= Math.max(UNLOCK_RPM, UNLOCK_SHARE * a);
    }

    /** The energy (SU seconds) a flywheel spinning at {@code rpm} holds. */
    public static double energy(double rpm) {
        return 0.5 * inertia() * rpm * rpm;
    }

    /** {@code w} moved toward {@code target} by at most {@code step} (RPM), never past it. */
    public static double approach(double w, double target, double step) {
        if (!(step > 0.0)) return w;
        if (w < target) return Math.min(target, w + step);
        return Math.max(target, w - step);
    }

    /** The speed a coasting flywheel at {@code w} drives its network at: whole RPM, never 0 while it turns. */
    public static float quantize(double w) {
        double r = Math.rint(w);
        if (r == 0.0) r = Math.signum(w);
        return (float) r;
    }

    /** Whether a coasting flywheel driving its network at {@code driving} should retune it to {@code wanted}. */
    public static boolean stepDue(float driving, float wanted) {
        if (wanted == driving) return false;
        return Math.abs(wanted - driving) >= Math.max(STEP_RPM, STEP_SHARE * Math.abs(driving));
    }

    // ---- taking over when a source goes ---------------------------------------------------------------------

    /** A flywheel whose driving source was just removed while it spins: it takes over when Create's removal ends. */
    public static void lostSource(BlockEntity flywheel) {
        if (!takingOver) PENDING.add(flywheel);
    }

    /**
     * Create finished clearing what the block at {@code pos} drove ({@code RotationPropagator.handleRemoved}). A block
     * still in place there is being detached to be attached again in the same call (a generator changing its speed, a
     * gearshift or belt being rebuilt): its network is about to be driven again, so the wheels wait for that
     * ({@link #takeOverPending} at the end of Create's {@code handleAdded} or of the generator's speed update, at the latest
     * their own tick). Taking over at once there made a wheel spinning at a creative motor's old speed overpower the
     * motor itself (an equal speed overpowers in Create), so the motor's own attach at its new speed found itself in the
     * wheel's network, Create's "cycle", and the motor popped: the owner's motor raised from 16 RPM, the same way round.
     * A block really removed (broken, its block entity gone) lets the wheels take over at once.
     */
    public static void sourceRemoved(Level level, BlockPos pos, BlockEntity removed) {
        if (removed != null && !removed.isRemoved() && level.getBlockEntity(pos) == removed) return;
        takeOverPending();
    }

    /** Create finished removing a source: every flywheel left spinning without one drives its network now. */
    public static void takeOverPending() {
        if (takingOver || PENDING.isEmpty()) return;
        takingOver = true;
        try {
            List<BlockEntity> due = new ArrayList<>(PENDING);
            PENDING.clear();
            // the fastest first: it drives, the others on its network join it and give it their surplus (a slower one
            // driving first had the faster ones overpowered by it and braked down to it)
            due.sort((a, b) -> Double.compare(Math.abs(b instanceof FlywheelSpin sb ? sb.camafy$spin() : 0.0),
                    Math.abs(a instanceof FlywheelSpin sa ? sa.camafy$spin() : 0.0)));
            debug("take-over pending: {}", due.stream().map(be -> be.getBlockPos().toShortString() + "@"
                    + (be instanceof FlywheelSpin s ? String.format(java.util.Locale.ROOT, "%.1f", s.camafy$spin()) : "?")).toList());
            for (BlockEntity be : due) {
                if (be instanceof FlywheelSpin spin && !be.isRemoved()) spin.camafy$takeOver();
            }
        } finally {
            takingOver = false;
        }
    }

    // ---- the propagation guard ---------------------------------------------------------------------------------

    private static final String FORCED_GUARD = System.getProperty("camafy.propagationGuard");
    /** Create's propagation deeper than this (blocks propagated into, one inside the other) is cut off. */
    public static final int PROPAGATION_DEPTH_LIMIT = 1024;
    /** The same block re-sourced this many times in a row (flipping between two neighbours): cut off. */
    public static final int PROPAGATION_SAME_BLOCK_LIMIT = 32;
    private static final java.util.concurrent.atomic.AtomicLong PROPAGATION_CUTS = new java.util.concurrent.atomic.AtomicLong();
    private static volatile String lastPropagationCut = "";
    private static long lastPropagationCutLog = Long.MIN_VALUE / 2;

    /**
     * Whether Create's kinetic propagation is cut off, with a log line, instead of overflowing the stack ({@code
     * create.propagationGuard}, or {@code -Dcamafy.propagationGuard}; a backstop, on whether or not flywheels store
     * energy: 0.1.41 crashed a coasting line of flywheels that way, see {@code RotationPropagatorFlywheelMixin}).
     */
    public static boolean propagationGuard() {
        if (FORCED_GUARD != null && !FORCED_GUARD.isBlank()) return Boolean.parseBoolean(FORCED_GUARD.trim());
        return CamafyConfig.createPropagationGuard();
    }

    /** How often the guard has cut a propagation off since startup (game tests: it must not move). */
    public static long propagationCuts() {
        return PROPAGATION_CUTS.get();
    }

    /** What the last cut found (the block, its depth and run, its neighbours), for tests and logs. */
    public static String lastPropagationCut() {
        return lastPropagationCut;
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** What the flywheels do to Create's propagation, at debug level (the game tests' log keeps it). */
    public static void debug(String message, Object... args) {
        LOGGER.debug("[Camafy flywheels] " + message, args);
    }

    /** The guard cut a propagation off at {@code what}: counted, and logged at most every ten seconds. */
    public static void propagationCut(String what) {
        PROPAGATION_CUTS.incrementAndGet();
        lastPropagationCut = what;
        long now = System.nanoTime();
        if (now - lastPropagationCutLog < 10_000_000_000L) return;
        lastPropagationCutLog = now;
        com.mojang.logging.LogUtils.getLogger().warn("Camafy: Create's kinetic propagation was cut off (a loop that would have"
                + " overflowed the stack; create.propagationGuard): {}", what);
    }
}
