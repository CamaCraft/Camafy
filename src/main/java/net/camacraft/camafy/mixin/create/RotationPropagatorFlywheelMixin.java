package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.registries.ForgeRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Create's rotation propagation and real flywheels ({@link CreateFlywheels}; Create 6.0.x only). Plain Mixin.
 * <ul>
 *   <li>When Create has removed a source and cleared what it drove, a flywheel left spinning there takes over at once
 *   (before any machine on it ticks at rest: a bearing would set its contraption down); when the block is only being
 *   re-attached (a generator changing its speed), at the end of that attach, if nothing drives it then
 *   ({@link CreateFlywheels#sourceRemoved}).</li>
 *   <li>Two trees meeting with opposite speeds make Create pop a block (a speed conflict); when one of them is driven by
 *   a coasting flywheel, the flywheel yields instead (stops driving) and the other tree's source takes it over: the wheel
 *   is then braked and spun up the other way, loading that network.</li>
 *   <li>A driven flywheel's far face is a slipping clutch ({@link #camafy$flywheelFarSide}), and Create's propagation is
 *   cut off before it can overflow the stack ({@link #camafy$enterPropagation}).</li>
 * </ul>
 */
@Mixin(value = RotationPropagator.class, remap = false)
public abstract class RotationPropagatorFlywheelMixin {

    /**
     * A driven flywheel is the speed source of its far side (everything past it, away from its own source), like a
     * slipping clutch ({@code create.flywheelFarSideFollowsWheel}). The speed Create hands from the wheel to a block on
     * its far face is scaled by the wheel's far-side speed over its shaft's, so the far side turns at the wheel's spin
     * (0: Create leaves it unconnected, a disengaged clutch), and:
     * <ul>
     *   <li>a block the wheel sources hands exactly the wheel's own speed back (both ends of every propagation agree:
     *   no false speed conflict or cycle);</li>
     *   <li>a block there that another source drives (two trees meeting at the clutch) and the wheel convey nothing to
     *   each other: the clutch slips, each tree keeps its speed, and when that source stops the far face takes the
     *   block over;</li>
     *   <li>a source of its own on the far face (a motor past the wheel, a coasting flywheel) is overpowered by the far
     *   face when it turns the same way no faster, Create's way; faster, or the other way, the clutch slips, and it
     *   never drives the wheel's shaft side: a shaft is rigid, only the far face slips.</li>
     * </ul>
     * 0.1.41 scaled the speed a far block handed back by the inverse ratio, the wheel's own speed over its far speed,
     * whatever that block's source: a block there faster than the far speed then "overpowered" the wheel, which took
     * it as its source at the block's own, unscaled speed, found its other shaft faster than its far speed in the same
     * way, took that one, and so on without end ({@code propagateNewSource} recursing on one block until the stack
     * overflowed: the owner's coasting line of flywheels, 2026-10-15), or, past the server's top speed, popped the
     * wheel.
     */
    @Inject(method = "getConveyedSpeed", at = @At("RETURN"), cancellable = true, require = 0)
    private static void camafy$flywheelFarSide(KineticBlockEntity from, KineticBlockEntity to, CallbackInfoReturnable<Float> cir) {
        float speed = cir.getReturnValueF();
        if (speed == 0.0f || !CreateFlywheels.farSideFollows()) return;
        if (from instanceof FlywheelSpin wheel && from.hasSource() && !to.getBlockPos().equals(from.source)) {
            // the wheel's far face to the block there
            float own = from.getTheoreticalSpeed();
            if (own == 0.0f) return;
            float out = wheel.camafy$outSpeed();
            float far = out == own ? speed : speed * out / own;
            if (to.hasSource()) {
                // its own far side, else another tree's block: the clutch slips between them
                if (!to.source.equals(from.getBlockPos())) far = 0.0f;
            } else {
                // a source of its own there: overpowered only turning the same way no faster than the far face
                float theirs = to.getTheoreticalSpeed();
                if (theirs != 0.0f && (Math.signum(theirs) != Math.signum(far) || Math.abs(theirs) > Math.abs(far))) far = 0.0f;
            }
            if (far != speed) cir.setReturnValue(far);
        } else if (to instanceof FlywheelSpin && to.hasSource() && !from.getBlockPos().equals(to.source)) {
            // the block at the wheel's far face back to the wheel: its own far side agrees with it by definition;
            // nothing else reaches the wheel's shaft through the clutch
            boolean ownFarSide = from.hasSource() && from.source.equals(to.getBlockPos());
            cir.setReturnValue(ownFarSide ? to.getTheoreticalSpeed() : 0.0f);
        }
    }

    // ---- the guard --------------------------------------------------------------------------------------------

    /** The blocks Create's propagation is inside, outermost first (the server thread alone propagates). */
    @Unique
    private static final List<KineticBlockEntity> camafy$inside = new ArrayList<>();
    /** For each of them, how many entries in a row below it are the same block. */
    @Unique
    private static final IntList camafy$runs = new IntArrayList();
    @Unique
    private static Level camafy$insideLevel;
    @Unique
    private static long camafy$insideTick = Long.MIN_VALUE;

    /**
     * Create's propagation cut off before it overflows the stack ({@code create.propagationGuard}): deeper than
     * {@value CreateFlywheels#PROPAGATION_DEPTH_LIMIT} blocks one inside the other, or the same block re-sourced
     * {@value CreateFlywheels#PROPAGATION_SAME_BLOCK_LIMIT} times in a row (the flip-flop above), the call is skipped,
     * counted and logged with the block's and its neighbours' state ({@link CreateFlywheels#propagationCut}). A
     * propagation that never returned (it threw) is forgotten at the next tick.
     */
    @Inject(method = "propagateNewSource", at = @At("HEAD"), cancellable = true, require = 0)
    private static void camafy$enterPropagation(KineticBlockEntity current, CallbackInfo ci) {
        if (!CreateFlywheels.propagationGuard()) return;
        Level level = current.getLevel();
        long tick = level == null ? Long.MIN_VALUE : level.getGameTime();
        if (!camafy$inside.isEmpty() && (level != camafy$insideLevel || tick != camafy$insideTick)) {
            camafy$inside.clear();
            camafy$runs.clear();
        }
        camafy$insideLevel = level;
        camafy$insideTick = tick;
        int depth = camafy$inside.size();
        int run = depth > 0 && camafy$inside.get(depth - 1) == current ? camafy$runs.getInt(depth - 1) + 1 : 0;
        if (run >= CreateFlywheels.PROPAGATION_SAME_BLOCK_LIMIT || depth >= CreateFlywheels.PROPAGATION_DEPTH_LIMIT) {
            CreateFlywheels.propagationCut(camafy$describe(current, depth, run));
            ci.cancel();
            return;
        }
        camafy$inside.add(current);
        camafy$runs.add(run);
    }

    @Inject(method = "propagateNewSource", at = @At("RETURN"), require = 0)
    private static void camafy$leavePropagation(KineticBlockEntity current, CallbackInfo ci) {
        int depth = camafy$inside.size();
        if (depth > 0 && camafy$inside.get(depth - 1) == current) {
            camafy$inside.remove(depth - 1);
            camafy$runs.removeInt(depth - 1);
        }
    }

    @Unique
    private static String camafy$describe(KineticBlockEntity be, int depth, int run) {
        StringBuilder s = new StringBuilder(camafy$one(be)).append(" at depth ").append(depth)
                .append(", the same block ").append(run).append(" times in a row; its neighbours:");
        try {
            for (KineticBlockEntity n : RotationPropagatorAccessor.camafy$connectedNeighbours(be)) s.append(' ').append(camafy$one(n));
        } catch (RuntimeException e) {
            s.append(" (unreadable: ").append(e).append(')');
        }
        return s.toString();
    }

    @Unique
    private static String camafy$one(KineticBlockEntity be) {
        StringBuilder s = new StringBuilder("[").append(ForgeRegistries.BLOCKS.getKey(be.getBlockState().getBlock()))
                .append(' ').append(be.getBlockPos().toShortString()).append(" speed ").append(be.getTheoreticalSpeed())
                .append(be.hasSource() ? " from " + be.source.toShortString() : " no source").append(" network ").append(be.network);
        if (be instanceof FlywheelSpin w) {
            s.append(String.format(Locale.ROOT, " spin %.1f out %s driving %s%s", w.camafy$spin(), w.camafy$outSpeed(),
                    w.camafy$drivingSpeed(), w.camafy$locked() ? " locked" : ""));
        }
        return s.append(']').toString();
    }

    // ---- taking over, yielding ------------------------------------------------------------------------------------

    @Inject(method = "handleRemoved", at = @At("RETURN"), require = 0)
    private static void camafy$flywheelsTakeOver(Level level, BlockPos pos, KineticBlockEntity removed, CallbackInfo ci) {
        if (level != null && !level.isClientSide && CreateFlywheels.on()) CreateFlywheels.sourceRemoved(level, pos, removed);
    }

    /** A block re-attached (a generator at its new speed): wheels its detach left without a source take over now. */
    @Inject(method = "handleAdded", at = @At("RETURN"), require = 0)
    private static void camafy$flywheelsTakeOverAfterAttach(Level level, BlockPos pos, KineticBlockEntity added, CallbackInfo ci) {
        if (level != null && !level.isClientSide && CreateFlywheels.on()) CreateFlywheels.takeOverPending();
    }

    /** The speed-conflict pop of {@code propagateNewSource} (its second {@code destroyBlock}: opposite directions). */
    @Redirect(method = "propagateNewSource", require = 0, at = @At(value = "INVOKE", remap = true, ordinal = 1,
            target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private static boolean camafy$coastingFlywheelYields(Level level, BlockPos pos, boolean drop) {
        if (CreateFlywheels.on() && (camafy$slipAtClutch(level, pos) || camafy$yieldNear(level, pos))) return false;
        return level.destroyBlock(pos, drop);
    }

    /**
     * The block at {@code pos} propagates the other way into a block that a driven flywheel's far face drives (a motor
     * past the wheel reversed), or is such a block and meets a tree turning the other way: the clutch slips, the far
     * face lets its block (and what it drives) go to the other tree, instead of Create's pop; whether it did. (The far
     * face takes them back when that source stops: Create's search for a new source finds the wheel.)
     */
    @Unique
    private static boolean camafy$slipAtClutch(Level level, BlockPos pos) {
        if (!CreateFlywheels.farSideFollows() || !(level.getBlockEntity(pos) instanceof KineticBlockEntity current)
                || current.getTheoreticalSpeed() == 0.0f) return false;
        boolean slipped = false;
        for (KineticBlockEntity n : RotationPropagatorAccessor.camafy$connectedNeighbours(current)) {
            if (!n.hasSource() || n.getTheoreticalSpeed() == 0.0f || n.source.equals(pos)) continue;
            if (!(level.getBlockEntity(n.source) instanceof KineticBlockEntity wheel) || !(wheel instanceof FlywheelSpin)
                    || !wheel.hasSource() || n.getBlockPos().equals(wheel.source)) continue;
            float handed = RotationPropagatorAccessor.camafy$conveyed(current, n);
            if (handed == 0.0f || Math.signum(handed) == Math.signum(n.getTheoreticalSpeed())) continue;
            CreateFlywheels.debug("clutch slips: {} at {} lets {} go to {}", wheel.getBlockPos(), handed, n.getBlockPos(), pos);
            n.detachKinetics();
            n.removeSource();
            n.sendData();
            slipped = true;
        }
        if (slipped) {
            camafy$repropagateNear(level, pos);
            return true;
        }
        // the block itself is one a driven wheel's far face drives, and it meets another tree (or a source of its own)
        // turning the other way: let go by the far face, it joins that tree
        if (!current.hasSource() || !(level.getBlockEntity(current.source) instanceof KineticBlockEntity wheel)
                || !(wheel instanceof FlywheelSpin) || !wheel.hasSource() || pos.equals(wheel.source)) return false;
        for (KineticBlockEntity n : RotationPropagatorAccessor.camafy$connectedNeighbours(current)) {
            if (n.getTheoreticalSpeed() == 0.0f || n.getBlockPos().equals(current.source) || n.hasSource() && n.source.equals(pos)) continue;
            float handed = RotationPropagatorAccessor.camafy$conveyed(current, n);
            if (handed == 0.0f || Math.signum(handed) == Math.signum(n.getTheoreticalSpeed())) continue;
            CreateFlywheels.debug("clutch slips: {} lets {} go to {} at {}", wheel.getBlockPos(), pos, n.getBlockPos(), n.getTheoreticalSpeed());
            current.detachKinetics();
            current.removeSource();
            current.sendData();
            n.attachKinetics();
            return true;
        }
        return false;
    }

    /**
     * Stops the coasting flywheel that drives the network of the block at {@code pos} or of a kinetic block next to it
     * (the two trees meeting there); whether there was one.
     */
    @Unique
    private static boolean camafy$yieldNear(Level level, BlockPos pos) {
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (!(level.getBlockEntity(at) instanceof KineticBlockEntity kinetic) || kinetic.network == null) continue;
            BlockEntity source = level.getBlockEntity(BlockPos.of(kinetic.network));
            if (source instanceof FlywheelSpin flywheel && flywheel.camafy$drivingSpeed() != 0.0f
                    && source instanceof KineticBlockEntity wheel && !wheel.hasSource()) {
                // stop driving: Create clears its tree, and the other tree propagates into it
                flywheel.camafy$yield();
                camafy$repropagateNear(level, pos);
                return true;
            }
        }
        return false;
    }

    /**
     * After a yield the wheel's tree stands cleared next to the other tree, which Create won't propagate into by itself
     * when its source is no overrun generator (a motor turned the other way and faster than the wheel became a source of
     * its own: nothing re-propagated it, so the line stood still while the motor turned alone, and the wheel, yielding
     * again each time it took over, ran down): the first turning block there (the one met, else a neighbour) propagates
     * its speed into it now.
     */
    @Unique
    private static void camafy$repropagateNear(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof KineticBlockEntity at && at.getSpeed() != 0.0f) {
            at.attachKinetics();
            return;
        }
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (level.getBlockEntity(near) instanceof KineticBlockEntity k && k.getSpeed() != 0.0f
                    && !(k instanceof FlywheelSpin f && f.camafy$drivingSpeed() != 0.0f)) {
                k.attachKinetics();
                return;
            }
        }
    }
}
