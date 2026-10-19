package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.flywheel.FlywheelBlockEntity;
import com.simibubi.create.content.kinetics.speedController.SpeedControllerBlockEntity;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.createmod.catnip.animation.LerpedFloat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Create's flywheel as a real flywheel ({@link CreateFlywheels}; {@code create.flywheelsStoreEnergy}; Create 6.0.x only,
 * gated in {@code CamafyMixinPlugin}). Plain Mixin. Overrides a few of {@link KineticBlockEntity}'s methods on the
 * flywheel alone (what it generates, its capacity and stress impact, losing its source, its goggle lines) and keeps its
 * own spin through its tick, saved and synced with its data.
 */
@Mixin(value = FlywheelBlockEntity.class, remap = false)
public abstract class FlywheelBlockEntityMixin extends KineticBlockEntity implements FlywheelSpin {

    @Shadow
    LerpedFloat visualSpeed;

    /** The wheel's own spin (RPM, signed). */
    @Unique
    private double camafy$spin;
    /** The speed it drives its network at while it is the source; 0 while it isn't. */
    @Unique
    private float camafy$driving;
    /** The stress impact (SU per RPM) it puts on its network: + while spun up, - while giving. */
    @Unique
    private float camafy$impact;
    /** The spin's change over the last tick (RPM per tick), sent so clients draw it between updates. */
    @Unique
    private double camafy$rate;
    @Unique
    private double camafy$sentSpin = Double.NaN;
    @Unique
    private double camafy$sentRate;
    @Unique
    private long camafy$sentTick;
    @Unique
    private long camafy$lastStep = Long.MIN_VALUE / 2;
    /** Client: the server keeps this wheel's spin (else Create's own drawing). */
    @Unique
    private boolean camafy$known;
    /** When it last yielded to a source turning the other way (it waits a second before driving by itself again). */
    @Unique
    private long camafy$yieldedAt = Long.MIN_VALUE / 2;
    /** It turns with what drives it (its shaft, or the flywheel driving its network): see {@link #camafy$locked()}. */
    @Unique
    private boolean camafy$locked;
    /** While it drives its network: the other flywheels locked to it (their capacity is its network's too). */
    @Unique
    private int camafy$lockedPeers;
    /** The nearest flywheel up its drive line (Create's source chain), looked up every 10 ticks; null for none. */
    @Unique
    private BlockPos camafy$upstreamPos;
    @Unique
    private long camafy$upstreamTick = Long.MIN_VALUE / 2;
    /** This tick it follows the flywheel up its drive line, still being spun up (a wave), not its shaft. */
    @Unique
    private boolean camafy$cascading;
    /** The speed its far side turns at ({@link #camafy$outSpeed()}); saved, so a loaded world's far side agrees with it. */
    @Unique
    private float camafy$out;
    @Unique
    private long camafy$lastFarStep = Long.MIN_VALUE / 2;
    @Unique
    private long camafy$lastFarCheck = Long.MIN_VALUE / 2;
    /** The wheel up its drive line's {@link #camafy$unsplitFactor()} (1 for none), as of its last look-up. */
    @Unique
    private double camafy$upFactor = 1.0;
    /** The coasting flywheel driving its network that it followed last tick (null for none). */
    @Unique
    private BlockPos camafy$rootPos;
    /**
     * This tick it follows a coasting flywheel ({@link #camafy$followsRoot}), the same one as last tick
     * ({@link #camafy$sameRoot}). A wheel locked to a motor stays locked when the motor stops and a wheel of its line
     * drives on (that wheel's first step, the whole line's load on it, can be several RPM).
     */
    @Unique
    private boolean camafy$sameRoot;
    @Unique
    private boolean camafy$followsRoot;

    private FlywheelBlockEntityMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    // ---- FlywheelSpin ---------------------------------------------------------------------------------------

    @Override
    public double camafy$spin() {
        return camafy$spin;
    }

    @Override
    public void camafy$setSpin(double rpm) {
        camafy$spin = rpm;
    }

    @Override
    public float camafy$drivingSpeed() {
        return camafy$driving;
    }

    @Override
    public float camafy$impact() {
        return camafy$impact;
    }

    @Override
    public boolean camafy$locked() {
        return camafy$locked;
    }

    @Override
    public float camafy$outSpeed() {
        return camafy$out;
    }

    @Override
    public void camafy$setOutSpeed(float out) {
        camafy$out = out;
    }

    @Override
    public double camafy$unsplitFactor() {
        float own = getTheoreticalSpeed();
        // not driven (it drives its network, or stands still): nothing lags before it; a locked wheel's far side turns with
        // its shaft (retuned the same tick, or the next when it ticks first)
        if (!hasSource()) return 1.0;
        return !camafy$locked && camafy$out != 0.0f && own != 0.0f ? camafy$upFactor * own / camafy$out : camafy$upFactor;
    }

    @Override
    public void camafy$takeOver() {
        if (level == null || level.isClientSide || !CreateFlywheels.on() || hasSource() || camafy$driving != 0.0f) return;
        if (Math.abs(camafy$spin) < CreateFlywheels.MIN_RPM) return;
        CreateFlywheels.debug("wheel {} takes over at {} (spin {})", worldPosition, CreateFlywheels.quantize(camafy$spin), camafy$spin);
        camafy$startDriving(CreateFlywheels.quantize(CreateFlywheels.clampToTop(camafy$spin)));
    }

    @Override
    public void camafy$yield() {
        if (level == null || level.isClientSide || camafy$driving == 0.0f) return;
        camafy$yieldedAt = level.getGameTime();
        camafy$stopDriving();
    }

    // ---- Create's kinetic hooks, overridden on the flywheel ---------------------------------------------------

    @Override
    public float getGeneratedSpeed() {
        return camafy$driving != 0.0f && CreateFlywheels.on() ? camafy$driving : super.getGeneratedSpeed();
    }

    @Override
    public float calculateAddedStressCapacity() {
        float base = super.calculateAddedStressCapacity();
        if (camafy$driving == 0.0f || !CreateFlywheels.on()) return base;
        // every flywheel locked to it gives through its own shaft too: a line of them drives a heavier network
        float capacity = base + (float) (CreateFlywheels.torque() * (1 + camafy$lockedPeers));
        this.lastCapacityProvided = capacity;
        return capacity;
    }

    @Override
    public float calculateStressApplied() {
        float base = super.calculateStressApplied();
        if (camafy$impact == 0.0f || !CreateFlywheels.on()) return base;
        float total = base + camafy$impact;
        this.lastStressApplied = total;
        return total;
    }

    @Override
    public void removeSource() {
        if (level != null && !level.isClientSide) CreateFlywheels.debug("wheel {} loses its source {} (spin {}, speed {})", worldPosition, source, camafy$spin, speed);
        super.removeSource();
        // its drive was taken away while it spins: it drives its network itself as soon as Create's removal is done
        if (level != null && !level.isClientSide && CreateFlywheels.on() && Math.abs(camafy$spin) >= CreateFlywheels.MIN_RPM) {
            CreateFlywheels.lostSource(this);
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        boolean added = super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        if (level == null || !level.isClientSide || !camafy$known) return added;
        // of the energy at the server's top speed (Create's maxRotationSpeed: 256 by default; at the owner's 1024 the
        // readout said 100% until the wheel was down to 256)
        double stored = CreateFlywheels.storedShare(camafy$spin);
        tooltip.add(Component.literal("    ").append(Component.translatableWithFallback("camafy.create.flywheel.spin",
                "Flywheel spin: %s RPM (%s%% of its top energy)", String.format(Locale.ROOT, "%.0f", Math.abs(camafy$spin)),
                String.format(Locale.ROOT, "%.0f", stored * 100.0)).withStyle(ChatFormatting.GRAY)));
        return true;
    }

    // ---- the tick -----------------------------------------------------------------------------------------------

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void camafy$tick(CallbackInfo ci) {
        if (level == null) return;
        if (level.isClientSide) {
            if (camafy$known) {
                // drawn between the server's updates by its rate; a wheel slowing down stops at rest, never past it
                double next = camafy$spin + camafy$rate;
                camafy$spin = camafy$spin != 0.0 && Math.signum(next) != Math.signum(camafy$spin) ? 0.0 : next;
            }
            return;
        }
        if (!CreateFlywheels.on()) {
            if (camafy$driving != 0.0f || camafy$impact != 0.0f) camafy$standDown();
            return;
        }
        camafy$serverTick();
    }

    /** Client: the wheel is drawn at its own spin, not its shaft's speed. */
    @Redirect(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/flywheel/FlywheelBlockEntity;getSpeed()F"))
    private float camafy$drawnSpeed(FlywheelBlockEntity self) {
        return camafy$known ? (float) camafy$spin : self.getSpeed();
    }

    /**
     * The server's step. Driven (it has a source): it follows its shaft, or, while the flywheel up its drive line is still
     * being spun up, that wheel (never faster than it: a line spins up as a wave), taking or giving torque in proportion to
     * its slip ({@link CreateFlywheels#coupling}, at most {@code flywheelTorque}, a take no more than the network can
     * spare); close enough, it locks and turns with its shaft. On a network a coasting flywheel drives it follows that
     * wheel's own (continuous) spin and, locked, is one body with it: the driving wheel slows the energy of all of them
     * by the network's whole stress ({@code E = 1/2 (I + sum I r^2) w^2}, {@code dE = -stress dt}), and their capacity
     * adds up. Before 0.1.38 each wheel of a line was braked to the network's speed on its own (its surplus thrown away),
     * and a wheel whose take had overstressed the network dropped it the next tick and took it again the tick after: the
     * overstress flickered, Create counted every flicker against every block of the network (its flicker score, 5 a
     * change), and the next speed change propagated from a wheel past 128 broke it (the owner's line of flywheels,
     * several breaking at once).
     */
    @Unique
    private void camafy$serverTick() {
        double dt = 0.05;
        double inertia = CreateFlywheels.inertia();
        double friction = CreateFlywheels.friction();
        double torque = CreateFlywheels.torque();
        double k = CreateFlywheels.coupling();
        double before = camafy$spin;
        double w = CreateFlywheels.clampToTop(camafy$spin);
        float impact = camafy$impact;
        boolean locked = false;
        int peers = 0;
        long now = level.getGameTime();
        if (hasSource()) {
            // driven by another source (it overpowered the wheel's own drive, if it had one)
            if (camafy$driving != 0.0f) camafy$stopDriving();
            float wn = getTheoreticalSpeed();
            if (wn == 0.0f) {
                // the shaft doesn't turn: the wheel freewheels on its bearing
                w = CreateFlywheels.approach(w, 0.0, friction / inertia * dt);
                impact = 0.0f;
            } else {
                double target = camafy$target(wn, now);
                // locked to a coasting flywheel, it stays locked: that wheel's spin moves smoothly, but by several RPM a tick
                // under a heavy load, and a wheel ticking before it reads it a tick late (a band around it unlocked the
                // line's wheels one by one, each then coasting on its own: 18 RPM apart)
                double band = camafy$sameRoot ? Math.max(8.0, 0.25 * Math.abs(target)) : Math.max(4.0, 0.1 * Math.abs(target));
                boolean stays = camafy$followsRoot && camafy$locked && Math.abs(w - target) <= band;
                if (!camafy$cascading && (stays || CreateFlywheels.locks(w, target, camafy$locked))) {
                    // turning with its shaft: the network pays its bearing's friction
                    w = target;
                    impact = (float) friction;
                    locked = true;
                } else if (Math.signum(w) == Math.signum(target) && Math.abs(w) > Math.abs(target)) {
                    // faster than what it follows: it gives its surplus to the network as it slows to it
                    double give = Math.min(torque, k * Math.abs(w - target));
                    impact = (float) -give;
                    w = CreateFlywheels.approach(w, target, (give + friction) / inertia * dt);
                } else {
                    // slower, or the other way round: it resists being spun up (inertia), loading the network in proportion
                    // to how far behind the shaft it is (a whole line of wheels at once, each by its own slip: "trying to
                    // turn the first will require a ton of stress units"), while it speeds up only as fast as what it
                    // follows lets it (the wheel before it in a line: the wave). A network that can't supply that
                    // overstresses (its machines stop and the wheels take what its sources give) until the wheels have
                    // caught up, once, as the load falls with their slip; switched off (flywheelSpinUpOverstresses), they
                    // take only what the network can spare. 0.1.37 took only the spare, and a wheel whose take had still
                    // overstressed the network dropped it the next tick and took it again the tick after.
                    // against the input's own speed: with the far sides following their wheels, a wheel's shaft turns at the
                    // wheel before it, but the input still feels every wheel down the line behind it
                    double drive = CreateFlywheels.farSideFollows() ? wn * camafy$upFactor : wn;
                    double want = Math.min(torque, k * Math.abs(drive - w));
                    if (!CreateFlywheels.spinUpOverstresses()) want = Math.max(0.0, Math.min(want, camafy$spareTorque(wn) - friction));
                    double share = isOverStressed() ? camafy$suppliedShare() : 1.0;
                    double push = Math.min(want, k * Math.abs(target - w)) * share;
                    impact = (float) (want + friction);
                    w = CreateFlywheels.approach(w, target, push / inertia * dt);
                }
            }
        } else if (Math.abs(w) >= CreateFlywheels.MIN_RPM) {
            // nothing else drives it: it drives its network with every flywheel locked to it, every machine on it drawing on
            // their energy (as fast as their stress uses it); a network heavier than they can drive overstresses, Create
            // stops its machines, and they run down against them at their full torque. Unlocked wheels on it that spin
            // faster give it their surplus (it speeds up); slower ones take from it.
            double pooled = inertia;
            double power = friction * Math.abs(w);
            if (camafy$driving != 0.0f && hasNetwork()) {
                KineticNetwork network = getOrCreateNetwork();
                for (KineticBlockEntity m : network.members.keySet()) {
                    if (m == (Object) this || !(m instanceof FlywheelSpin peer) || !peer.camafy$locked() || m.isRemoved()) continue;
                    float mn = m.getTheoreticalSpeed();
                    if (mn == 0.0f) continue;
                    double r = mn / camafy$driving;
                    pooled += inertia * r * r;
                    peers++;
                }
                double mine = network.members.containsKey(this) ? network.getActualStressOf(this) : 0.0;
                // Create counts stress at the network's speed, which moves in steps behind the wheel's: the torque it
                // stands for (stress over that speed) times the wheel's own spin is what it draws now
                double drawn = isOverStressed() ? network.calculateCapacity() : network.calculateStress() - mine;
                power += drawn / Math.abs(camafy$driving) * Math.abs(w);
            }
            double energy = 0.5 * pooled * w * w - power * dt;
            w = CreateFlywheels.clampToTop(Math.signum(w) * Math.sqrt(Math.max(0.0, 2.0 * energy / pooled)));
            float wanted = CreateFlywheels.quantize(w);
            if (Math.abs(w) < CreateFlywheels.MIN_RPM) {
                w = 0.0;
                peers = 0;
                // the wheels locked to it are one body with it: they stop with it (reading its spin a tick late, they
                // were an RPM or so behind, took over one after another and stopped and started the network again)
                if (camafy$driving != 0.0f && hasNetwork()) {
                    for (KineticBlockEntity m : getOrCreateNetwork().members.keySet()) {
                        if (m != (Object) this && m instanceof FlywheelSpin peer && peer.camafy$locked()) peer.camafy$setSpin(0.0);
                    }
                }
                if (camafy$driving != 0.0f) camafy$stopDriving();
            } else if (camafy$driving == 0.0f) {
                if (now - camafy$yieldedAt >= 20) camafy$startDriving(wanted);
            } else if (CreateFlywheels.stepDue(camafy$driving, wanted) && (now - camafy$lastStep >= CreateFlywheels.STEP_TICKS
                    || Math.abs(wanted - camafy$driving) >= CreateFlywheels.LAG_SHARE * Math.abs(camafy$driving))) {
                // every few ticks, or at once when the network has fallen that far behind (a heavy load on a line slows
                // it several RPM a tick)
                camafy$retune(wanted, now);
            }
            impact = 0.0f;
        } else {
            w = 0.0;
            impact = 0.0f;
            if (camafy$driving != 0.0f) camafy$stopDriving();
        }
        camafy$spin = w;
        camafy$rate = w - before;
        camafy$locked = locked;
        camafy$farSide(locked, now);
        if (peers != camafy$lockedPeers) {
            camafy$lockedPeers = peers;
            if (camafy$driving != 0.0f) camafy$refreshNetwork();
        }
        if (Math.abs(impact - camafy$impact) > 0.01f) {
            camafy$impact = impact;
            if (hasNetwork() && getTheoreticalSpeed() != 0.0f) getOrCreateNetwork().updateStressFor(this, calculateStressApplied());
        }
        // tell the clients (they draw it between updates by its rate)
        boolean due = Double.isNaN(camafy$sentSpin)
                || Math.abs(w - camafy$sentSpin) >= 2.0 && now - camafy$sentTick >= 5
                || Math.abs(camafy$rate - camafy$sentRate) > 0.05 && now - camafy$sentTick >= 5
                || w != camafy$sentSpin && now - camafy$sentTick >= 40;
        if (due) {
            camafy$sentSpin = w;
            camafy$sentRate = camafy$rate;
            camafy$sentTick = now;
            sendData();
        }
    }

    /** The nearest flywheel up its drive line (Create's source chain), every 10 ticks, and its unsplit factor. */
    @Unique
    private void camafy$lookUpstream(long now) {
        if (now - camafy$upstreamTick >= 10) {
            camafy$upstreamTick = now;
            camafy$upstreamPos = null;
            BlockPos at = source;
            for (int i = 0; i < 64 && at != null && level.isLoaded(at); i++) {
                BlockEntity be = level.getBlockEntity(at);
                if (be instanceof FlywheelSpin) {
                    camafy$upstreamPos = at;
                    break;
                }
                if (!(be instanceof KineticBlockEntity kinetic) || !kinetic.hasSource()) break;
                at = kinetic.source;
            }
        }
        camafy$upFactor = camafy$upstreamPos != null && level.getBlockEntity(camafy$upstreamPos) instanceof FlywheelSpin up
                ? up.camafy$unsplitFactor() : 1.0;
        if (!(camafy$upFactor > 0.0) || !Double.isFinite(camafy$upFactor)) camafy$upFactor = 1.0;
    }

    /**
     * Its far side ({@link CreateFlywheels#farSideFollows}): driven, the wheel is the speed source of everything past it.
     * It turns at the wheel's spin in whole RPM, retuned in steps (an RPM or 4%, every few ticks, at once when 10%
     * behind or when the wheel locks to its shaft) by scaling every speed past it as a coasting wheel retunes its network:
     * nothing stops and starts, so Create's flicker score never moves. Still, the wheel leaves its far side unconnected
     * (attached once it turns an RPM, detached when it stops). Its far side stays in its network: its machines load the
     * input that drives the wheel; coasting, the wheel drives everything and their load drains it. Switched off with a
     * far side at the wheel's speed, the far side is handed back to Create's propagation at once.
     */
    @Unique
    private void camafy$farSide(boolean locked, long now) {
        // every half second: a block next to the wheel left dead (its source stopped: a motor set to 0 re-takes its
        // shaft with its old speed as Create detaches it, and Create's validation then clears the shaft for good, with
        // nothing to propagate into it again) is taken by the wheel; at a driven wheel's far face a slower source there
        // is taken over by the far face
        if (this.speed != 0.0f && (hasSource() ? camafy$out != 0.0f : camafy$driving != 0.0f) && now - camafy$lastFarCheck >= 10) {
            camafy$lastFarCheck = now;
            camafy$takeOverFarFace();
        }
        if (!hasSource()) {
            camafy$out = camafy$driving;
            return;
        }
        float wn = getTheoreticalSpeed();
        if (!CreateFlywheels.farSideFollows()) {
            if (camafy$out != wn && wn != 0.0f) {
                camafy$out = wn;
                detachKinetics();
                attachKinetics();
            }
            return;
        }
        float want;
        if (wn == 0.0f) want = 0.0f;
        else if (locked) want = wn;
        else want = Math.abs(camafy$spin) < CreateFlywheels.MIN_RPM ? 0.0f : CreateFlywheels.quantize(CreateFlywheels.clampToTop(camafy$spin));
        float out = camafy$out;
        if (want == out) return;
        if (out == 0.0f || want == 0.0f || Math.signum(want) != Math.signum(out)) {
            // started, stopped or turned round: through rest, Create's way (the far side cleared, then propagated anew)
            CreateFlywheels.debug("far side {}: through rest {} -> {} (shaft {})", worldPosition, out, want, wn);
            camafy$out = 0.0f;
            if (wn != 0.0f) detachKinetics();
            camafy$out = want;
            if (want != 0.0f) attachKinetics();
            camafy$lastFarStep = now;
            return;
        }
        boolean due = locked || CreateFlywheels.stepDue(out, want) && (now - camafy$lastFarStep >= CreateFlywheels.STEP_TICKS
                || Math.abs(want - out) >= CreateFlywheels.LAG_SHARE * Math.abs(out));
        if (!due) return;
        camafy$out = want;
        camafy$respeed(camafy$segment());
        camafy$lastFarStep = now;
        if (hasNetwork()) getOrCreateNetwork().updateStress();
        camafy$takeOverFarFace();
    }

    /**
     * The blocks at the wheel's far face that aren't its own far side, on every far step and every half second: a block
     * left dead there (no source, still; or sourced by a block that has stopped: a motor set to 0 re-takes its shaft with
     * its old speed as Create detaches it, and Create's validation then clears the shaft for good, with nothing to
     * propagate into it again) is taken by the far face; a source of its own there (a motor past the wheel, a flywheel
     * coasting there) turning the same way and no faster than the far face is overpowered by it, Create's way (the faster
     * source wins; it and its tree join the wheel's), as it would be at any propagation; while it is faster, or turns the
     * other way, the clutch slips and nothing is conveyed ({@code RotationPropagatorFlywheelMixin.camafy$flywheelFarSide}).
     */
    @Unique
    private void camafy$takeOverFarFace() {
        if (this.speed == 0.0f || (hasSource() ? camafy$out == 0.0f : camafy$driving == 0.0f)) return;
        boolean attach = false;
        for (KineticBlockEntity n : RotationPropagatorAccessor.camafy$connectedNeighbours(this)) {
            if (n.getBlockPos().equals(source)) continue;
            if (n.hasSource()) {
                if (n.source.equals(worldPosition)) continue;
                if (level.getBlockEntity(n.source) instanceof KineticBlockEntity its && its.getTheoreticalSpeed() != 0.0f) continue;
                // sourced by a stopped block: what Create's validation would do, now
                CreateFlywheels.debug("far face {}: {} sourced by a stopped block at {}: cleared", worldPosition, n.getBlockPos(), n.source);
                n.detachKinetics();
                n.removeSource();
                n.sendData();
                attach = true;
            } else if (n.getTheoreticalSpeed() == 0.0f) {
                CreateFlywheels.debug("far face {}: {} dead (no source, still)", worldPosition, n.getBlockPos());
                attach = true;
            } else if (hasSource() && RotationPropagatorAccessor.camafy$conveyed(this, n) != 0.0f) {
                CreateFlywheels.debug("far face {}: {} a slower source of its own at {}", worldPosition, n.getBlockPos(), n.getTheoreticalSpeed());
                attach = true;
            }
        }
        if (attach) attachKinetics();
    }

    /**
     * Sets each block of {@code segment} (in the order {@link #camafy$segment()} finds them: a block after the one that
     * turns it) to the speed Create's own propagation hands it from that block: exact, and never through rest.
     */
    @Unique
    private void camafy$respeed(List<KineticBlockEntity> segment) {
        for (KineticBlockEntity c : segment) {
            if (c.isRemoved() || c.source == null || !(level.getBlockEntity(c.source) instanceof KineticBlockEntity parent)) continue;
            float speed = net.camacraft.camafy.mixin.create.RotationPropagatorAccessor.camafy$conveyed(parent, c);
            if (speed == 0.0f) continue;
            // a locked wheel's far side turns with its shaft: set before what it turns is reached (it comes after it)
            if (c instanceof FlywheelSpin wheel && wheel.camafy$locked() && c.hasSource()) wheel.camafy$setOutSpeed(speed);
            if (speed == c.getTheoreticalSpeed()) continue;
            float was = c.getSpeed();
            c.setSpeed(speed);
            c.onSpeedChanged(was);
            c.sendData();
        }
    }

    /**
     * What this wheel turns the speed of: every block of its network whose source chain leads back to it, stopping at the
     * flywheels among them that lag their shafts when far sides follow their wheels (each turns its own far side); a locked
     * wheel's far side is retuned with it in the same step (a wheel further on read the step a tick late otherwise).
     */
    @Unique
    private List<KineticBlockEntity> camafy$segment() {
        if (!hasNetwork()) return List.of();
        java.util.Map<BlockPos, List<KineticBlockEntity>> children = new java.util.HashMap<>();
        for (KineticBlockEntity m : getOrCreateNetwork().members.keySet()) {
            if (m == (Object) this || m.isRemoved() || !m.hasSource()) continue;
            children.computeIfAbsent(m.source, p -> new ArrayList<>()).add(m);
        }
        boolean split = CreateFlywheels.farSideFollows();
        List<KineticBlockEntity> out = new ArrayList<>();
        java.util.ArrayDeque<BlockPos> frontier = new java.util.ArrayDeque<>();
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        frontier.add(worldPosition);
        seen.add(worldPosition);
        while (!frontier.isEmpty()) {
            for (KineticBlockEntity c : children.getOrDefault(frontier.poll(), List.of())) {
                if (!seen.add(c.getBlockPos())) continue;
                out.add(c);
                if (split && c instanceof FlywheelSpin wheel && !wheel.camafy$locked()) continue;
                frontier.add(c.getBlockPos());
            }
        }
        return out;
    }

    /**
     * What a driven wheel follows (RPM, continuous): on a network a coasting flywheel drives, that wheel's own spin at this
     * wheel's ratio (the network itself turns in steps); else, while the nearest flywheel up its drive line is still being
     * spun up (slower than its shaft, the same way round), that wheel's spin at the ratio between them
     * ({@link #camafy$cascading} set: it never locks to it); else its shaft's speed.
     */
    @Unique
    private double camafy$target(float wn, long now) {
        camafy$cascading = false;
        camafy$sameRoot = false;
        camafy$followsRoot = false;
        camafy$lookUpstream(now);
        // a wheel up the line still lagging turns this one's shaft at its own speed (far sides following): this one
        // follows its shaft then, not the coasting wheel's spin
        boolean lagBetween = CreateFlywheels.farSideFollows() && Math.abs(camafy$upFactor - 1.0) > 1.0E-3;
        if (network != null && !lagBetween) {
            BlockPos rootPos = BlockPos.of(network);
            if (!rootPos.equals(worldPosition) && level.isLoaded(rootPos)
                    && level.getBlockEntity(rootPos) instanceof FlywheelSpin root && root.camafy$drivingSpeed() != 0.0f) {
                camafy$followsRoot = true;
                camafy$sameRoot = rootPos.equals(camafy$rootPos);
                camafy$rootPos = rootPos;
                return wn * root.camafy$spin() / root.camafy$drivingSpeed();
            }
        }
        camafy$rootPos = null;
        if (CreateFlywheels.farSideFollows()) return wn;
        if (camafy$upstreamPos != null && level.getBlockEntity(camafy$upstreamPos) instanceof FlywheelSpin up
                && up instanceof KineticBlockEntity upKinetic) {
            float upn = upKinetic.getTheoreticalSpeed();
            double upSpin = up.camafy$spin();
            if (upn != 0.0f && !up.camafy$locked() && Math.signum(upSpin) == Math.signum(upn) && Math.abs(upSpin) < Math.abs(upn)) {
                camafy$cascading = true;
                return wn * upSpin / upn;
            }
        }
        return wn;
    }

    /** On an overstressed network: the share of every consumer's stress its sources supply (their capacity over it). */
    @Unique
    private double camafy$suppliedShare() {
        if (!hasNetwork()) return 0.0;
        KineticNetwork network = getOrCreateNetwork();
        double stress = network.calculateStress();
        return stress > 0.0 ? Math.max(0.0, Math.min(1.0, network.calculateCapacity() / stress)) : 1.0;
    }

    /** What the network can spare for spinning it up (SU per RPM at {@code wn}): its capacity less the rest of its stress. */
    @Unique
    private double camafy$spareTorque(float wn) {
        if (!hasNetwork()) return 0.0;
        KineticNetwork network = getOrCreateNetwork();
        double mine = network.members.containsKey(this) ? network.getActualStressOf(this) : 0.0;
        double others = network.calculateStress() - mine;
        return Math.max(0.0, (network.calculateCapacity() - others) * 0.98) / Math.max(1.0, Math.abs(wn));
    }

    /** What its network's machines draw on it (SU per RPM: their stress impacts together). */
    @Unique
    private double camafy$loadTorque() {
        if (!hasNetwork()) return 0.0;
        KineticNetwork network = getOrCreateNetwork();
        double mine = network.members.containsKey(this) ? network.getActualStressOf(this) : 0.0;
        return (network.calculateStress() - mine) / Math.max(1.0, Math.abs(camafy$driving));
    }

    /** Becomes its network's source at {@code speed} (Create's way for a generator that starts turning). */
    @Unique
    private void camafy$startDriving(float speed) {
        CreateFlywheels.debug("wheel {} starts driving at {} (speed {}, network {}, source {})", worldPosition, speed, this.speed, network, source);
        float prev = getSpeed();
        camafy$driving = speed;
        camafy$impact = 0.0f;
        if (this.speed == 0.0f || !hasNetwork()) {
            setSpeed(speed);
            setNetwork(worldPosition.asLong());
            attachKinetics();
        } else {
            detachKinetics();
            if (hasSource()) {
                // taken over by a tree the detach's search found (see camafy$stopDriving): driven, not driving
                CreateFlywheels.debug("wheel {} taken over while restarting: {} from {}", worldPosition, this.speed, source);
                camafy$driving = 0.0f;
                onSpeedChanged(prev);
                sendData();
                return;
            }
            setSpeed(speed);
            attachKinetics();
        }
        camafy$refreshNetwork();
        onSpeedChanged(prev);
        sendData();
        camafy$lastStep = level.getGameTime();
    }

    /** Stops being its network's source: stopped, or overpowered by another. */
    @Unique
    private void camafy$stopDriving() {
        CreateFlywheels.debug("wheel {} stops driving (was {}, speed {}, source {}, spin {})", worldPosition, camafy$driving, this.speed, source, camafy$spin);
        camafy$driving = 0.0f;
        camafy$lockedPeers = 0;
        if (hasSource()) {
            // overpowered: only its capacity leaves the network it is now part of
            if (hasNetwork()) {
                KineticNetwork network = getOrCreateNetwork();
                network.sources.remove(this);
                network.updateCapacity();
            }
            return;
        }
        float prev = getSpeed();
        if (this.speed != 0.0f) detachKinetics();
        if (hasSource()) {
            // Create's search for a new source for what it drove found one for this wheel too (a tree past its clutch,
            // or its own far side turned by another wheel): it is driven now, at that speed (zeroing it here left it
            // sourced at 0, which Create's validation then cleared for good: a dead wheel in a coasting line)
            CreateFlywheels.debug("wheel {} taken over while stopping: {} from {}", worldPosition, this.speed, source);
            onSpeedChanged(prev);
            sendData();
            return;
        }
        setSpeed(0.0f);
        setNetwork(null);
        onSpeedChanged(prev);
        sendData();
    }

    /**
     * Retunes its network to {@code speed}: every machine's speed scaled by the same ratio (all speeds in a network are
     * the source's times fixed ratios), so nothing stops and restarts (Create's re-propagation would, and repeated it
     * counts as flickering and breaks blocks). A network with a speed controller (whose output doesn't follow its input)
     * is re-propagated Create's way instead, at most every {@value CreateFlywheels#REPROPAGATE_TICKS} ticks. A generator
     * on the network that would now turn it faster takes over.
     */
    @Unique
    private void camafy$retune(float speed, long now) {
        float old = camafy$driving;
        if (!hasNetwork() || old == 0.0f || Math.signum(old) != Math.signum(speed)) {
            CreateFlywheels.debug("wheel {} retunes through rest {} -> {} (network {})", worldPosition, old, speed, network);
            camafy$stopDriving();
            camafy$startDriving(speed);
            return;
        }
        KineticNetwork network = getOrCreateNetwork();
        List<KineticBlockEntity> members = new ArrayList<>(network.members.keySet());
        boolean controller = false;
        for (KineticBlockEntity m : members) {
            if (m instanceof SpeedControllerBlockEntity) {
                controller = true;
                break;
            }
        }
        if (controller) {
            if (now - camafy$lastStep < CreateFlywheels.REPROPAGATE_TICKS) return;
            float prev = getSpeed();
            camafy$driving = speed;
            detachKinetics();
            if (hasSource()) {
                camafy$driving = 0.0f;
                onSpeedChanged(prev);
                sendData();
                return;
            }
            setSpeed(speed);
            attachKinetics();
            camafy$refreshNetwork();
            onSpeedChanged(prev);
            sendData();
            camafy$lastStep = now;
            return;
        }
        camafy$driving = speed;
        float prev = getSpeed();
        setSpeed(speed);
        onSpeedChanged(prev);
        sendData();
        // what it turns (with far sides following their wheels, not what a wheel past it turns), each block at the speed
        // Create's own hand-off gives it from the block that turns it (0.1.38 scaled every speed by new over old, and
        // float steps left a line at 127.99998 RPM)
        camafy$respeed(camafy$segment());
        camafy$refreshNetwork();
        camafy$lastStep = now;
        // an overrunning clutch: a generator overrun by the wheel drives again once it would turn the network faster
        for (KineticBlockEntity m : members) {
            if (m != (Object) this && m instanceof GeneratingKineticBlockEntity g && !g.isRemoved() && g.hasSource() && g.isSource()
                    && Math.abs(g.getGeneratedSpeed()) > Math.abs(g.getTheoreticalSpeed())) {
                g.updateGeneratedRotation();
                break;
            }
        }
    }

    /** Has its network count its capacity and stress anew (as Create does after a generator's speed changes). */
    @Unique
    private void camafy$refreshNetwork() {
        if (!hasNetwork() || this.speed == 0.0f) return;
        KineticNetwork network = getOrCreateNetwork();
        network.updateCapacityFor(this, calculateAddedStressCapacity());
        network.updateStressFor(this, calculateStressApplied());
        network.updateStress();
    }

    /** The switch was turned off: a plain Create flywheel again. */
    @Unique
    private void camafy$standDown() {
        if (camafy$driving != 0.0f) camafy$stopDriving();
        camafy$impact = 0.0f;
        camafy$spin = 0.0;
        if (hasNetwork() && getTheoreticalSpeed() != 0.0f) getOrCreateNetwork().updateStressFor(this, calculateStressApplied());
        sendData();
    }

    // ---- saved and synced ---------------------------------------------------------------------------------------

    @Inject(method = "write", at = @At("TAIL"), require = 0)
    private void camafy$write(CompoundTag compound, boolean clientPacket, CallbackInfo ci) {
        if (!CreateFlywheels.on()) return;
        compound.putDouble("CamafySpin", camafy$spin);
        if (clientPacket) {
            compound.putDouble("CamafySpinRate", camafy$rate);
        } else {
            if (camafy$driving != 0.0f) compound.putFloat("CamafyDriving", camafy$driving);
            if (camafy$out != 0.0f) compound.putFloat("CamafyOut", camafy$out);
        }
    }

    @Inject(method = "read", at = @At("TAIL"), require = 0)
    private void camafy$read(CompoundTag compound, boolean clientPacket, CallbackInfo ci) {
        if (!compound.contains("CamafySpin")) {
            if (clientPacket) camafy$known = false;
            return;
        }
        camafy$spin = compound.getDouble("CamafySpin");
        if (clientPacket) {
            camafy$rate = compound.getDouble("CamafySpinRate");
            camafy$known = true;
            // follow the synced spin closely (Create's own chase is a 3 s lag behind the shaft)
            visualSpeed.chase(camafy$spin, 0.5f, LerpedFloat.Chaser.EXP);
        } else {
            // a flywheel placed down from a contraption keeps its spin but drives nothing until its tick says so
            camafy$driving = wasMoved ? 0.0f : compound.getFloat("CamafyDriving");
            camafy$out = wasMoved ? 0.0f : compound.getFloat("CamafyOut");
        }
    }
}
