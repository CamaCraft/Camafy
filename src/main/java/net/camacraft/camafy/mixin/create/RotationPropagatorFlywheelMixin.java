package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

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
 * </ul>
 */
@Mixin(value = RotationPropagator.class, remap = false)
public abstract class RotationPropagatorFlywheelMixin {

    /**
     * A driven flywheel is the speed source of its far side (everything past it, away from its own source): the speed
     * Create hands from it to a far neighbour is scaled by the wheel's far-side speed over its shaft's, and the speed a
     * far neighbour hands back to it by the inverse, so both ends of every propagation agree (no false speed conflict or
     * cycle) and nothing on the far side turns while the wheel is still (0: Create leaves them unconnected, like a
     * disengaged clutch). {@code create.flywheelFarSideFollowsWheel}.
     */
    @Inject(method = "getConveyedSpeed", at = @At("RETURN"), cancellable = true, require = 0)
    private static void camafy$flywheelFarSide(KineticBlockEntity from, KineticBlockEntity to, CallbackInfoReturnable<Float> cir) {
        float speed = cir.getReturnValueF();
        if (speed == 0.0f || !CreateFlywheels.farSideFollows()) return;
        if (from instanceof FlywheelSpin wheel && from.hasSource() && !to.getBlockPos().equals(from.source)) {
            float own = from.getTheoreticalSpeed();
            float out = wheel.camafy$outSpeed();
            if (own != 0.0f && out != own) cir.setReturnValue(speed * out / own);
        } else if (to instanceof FlywheelSpin wheel && to.hasSource() && !from.getBlockPos().equals(to.source)) {
            float own = to.getTheoreticalSpeed();
            float out = wheel.camafy$outSpeed();
            if (out != own) cir.setReturnValue(out == 0.0f ? 0.0f : speed * own / out);
        }
    }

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
        if (CreateFlywheels.on() && camafy$yieldNear(level, pos)) return false;
        return level.destroyBlock(pos, drop);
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
