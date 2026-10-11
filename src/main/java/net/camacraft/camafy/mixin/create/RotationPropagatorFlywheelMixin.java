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

/**
 * Create's rotation propagation and real flywheels ({@link CreateFlywheels}; Create 6.0.x only). Plain Mixin.
 * <ul>
 *   <li>When Create has removed a source and cleared what it drove, a flywheel left spinning there takes over at once
 *   (before any machine on it ticks at rest: a bearing would set its contraption down).</li>
 *   <li>Two trees meeting with opposite speeds make Create pop a block (a speed conflict); when one of them is driven by
 *   a coasting flywheel, the flywheel yields instead (stops driving) and the other tree's source takes it over: the wheel
 *   is then braked and spun up the other way, loading that network.</li>
 * </ul>
 */
@Mixin(value = RotationPropagator.class, remap = false)
public abstract class RotationPropagatorFlywheelMixin {

    @Inject(method = "handleRemoved", at = @At("RETURN"), require = 0)
    private static void camafy$flywheelsTakeOver(Level level, BlockPos pos, KineticBlockEntity removed, CallbackInfo ci) {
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
                // stop driving: Create clears its tree and the other tree's source propagates into it
                flywheel.camafy$yield();
                return true;
            }
        }
        return false;
    }
}
