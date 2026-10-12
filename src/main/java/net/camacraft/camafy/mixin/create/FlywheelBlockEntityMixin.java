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
    public void camafy$takeOver() {
        if (level == null || level.isClientSide || !CreateFlywheels.on() || hasSource() || camafy$driving != 0.0f) return;
        if (Math.abs(camafy$spin) < CreateFlywheels.MIN_RPM) return;
        camafy$startDriving(CreateFlywheels.quantize(camafy$spin));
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
        float capacity = base + (float) CreateFlywheels.torque();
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
        double stored = Math.min(1.0, (camafy$spin * camafy$spin) / (CreateFlywheels.TOP_RPM * CreateFlywheels.TOP_RPM));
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

    @Unique
    private void camafy$serverTick() {
        double dt = 0.05;
        double inertia = CreateFlywheels.inertia();
        double friction = CreateFlywheels.friction();
        double torque = CreateFlywheels.torque();
        double before = camafy$spin;
        double w = camafy$spin;
        float impact = 0.0f;
        long now = level.getGameTime();
        if (hasSource()) {
            // driven by another source (it overpowered the wheel's own drive, if it had one)
            if (camafy$driving != 0.0f) camafy$stopDriving();
            float wn = getTheoreticalSpeed();
            if (isOverStressed() || wn == 0.0f) {
                // the shaft doesn't turn: the wheel freewheels on its bearing
                w = CreateFlywheels.approach(w, 0.0, friction / inertia * dt);
            } else if (Math.signum(w) == Math.signum(wn) && Math.abs(w) > Math.abs(wn) + 0.05) {
                // faster than it is driven: it gives its surplus to the network as it slows to the network's speed
                impact = (float) -torque;
                w = CreateFlywheels.approach(w, wn, (torque + friction) / inertia * dt);
            } else if (Math.abs(w - wn) > 0.05) {
                // slower, or the other way round: the network takes it up to speed as hard as it can spare, its bearing's
                // friction included (taking all the spare and the friction on top overstressed a weak source, a hand crank
                // or a water wheel, every other tick, so it never spun the wheel up)
                double take = Math.max(0.0, Math.min(torque, camafy$spareTorque(wn) - friction));
                impact = (float) (take + friction);
                w = CreateFlywheels.approach(w, wn, take / inertia * dt);
            } else {
                // turning with its shaft: the network pays its bearing's friction
                w = wn;
                impact = (float) friction;
            }
        } else if (Math.abs(w) >= CreateFlywheels.MIN_RPM) {
            // nothing else drives it: it drives its network, every machine on it drawing on its spin (the energy goes as
            // fast as their stress uses it); a network heavier than it can drive overstresses, Create stops its machines,
            // and the wheel runs down against them at its full torque (it used to coast on as if nothing were on it)
            double load = camafy$driving == 0.0f ? 0.0 : isOverStressed() ? torque : camafy$loadTorque();
            w = CreateFlywheels.approach(w, 0.0, (Math.max(0.0, load) + friction) / inertia * dt);
            float wanted = CreateFlywheels.quantize(w);
            if (Math.abs(w) < CreateFlywheels.MIN_RPM) {
                w = 0.0;
                if (camafy$driving != 0.0f) camafy$stopDriving();
            } else if (camafy$driving == 0.0f) {
                if (now - camafy$yieldedAt >= 20) camafy$startDriving(wanted);
            } else if (CreateFlywheels.stepDue(camafy$driving, wanted) && now - camafy$lastStep >= CreateFlywheels.STEP_TICKS) {
                camafy$retune(wanted, now);
            }
        } else {
            w = 0.0;
            if (camafy$driving != 0.0f) camafy$stopDriving();
        }
        camafy$spin = w;
        camafy$rate = w - before;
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
        float prev = getSpeed();
        camafy$driving = speed;
        camafy$impact = 0.0f;
        if (this.speed == 0.0f || !hasNetwork()) {
            setSpeed(speed);
            setNetwork(worldPosition.asLong());
            attachKinetics();
        } else {
            detachKinetics();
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
        camafy$driving = 0.0f;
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
            setSpeed(speed);
            attachKinetics();
            camafy$refreshNetwork();
            onSpeedChanged(prev);
            sendData();
            camafy$lastStep = now;
            return;
        }
        float k = speed / old;
        camafy$driving = speed;
        for (KineticBlockEntity m : members) {
            if (m == (Object) this || m.isRemoved()) continue;
            float was = m.getSpeed();
            m.setSpeed(m.getTheoreticalSpeed() * k);
            m.onSpeedChanged(was);
            m.sendData();
        }
        float prev = getSpeed();
        setSpeed(speed);
        onSpeedChanged(prev);
        sendData();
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
        } else if (camafy$driving != 0.0f) {
            compound.putFloat("CamafyDriving", camafy$driving);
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
        }
    }
}
