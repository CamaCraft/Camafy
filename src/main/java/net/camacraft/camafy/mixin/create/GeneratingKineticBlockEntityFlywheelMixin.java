package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Generators and real flywheels ({@link CreateFlywheels}). Create 6.0.x only. Plain Mixin.
 * <ul>
 *   <li>A generator overrun by a coasting flywheel that is turned the other way: Create pops the generator (a speed
 *   conflict); instead the flywheel yields, the generator drives again on its next tick and the flywheel is braked and
 *   spun up its way.</li>
 *   <li>A generator's speed update done (it may have detached its network and not attached it again: set to 0): the
 *   flywheels it left spinning without a source take over ({@link CreateFlywheels#sourceRemoved}).</li>
 * </ul>
 */
@Mixin(value = GeneratingKineticBlockEntity.class, remap = false)
public abstract class GeneratingKineticBlockEntityFlywheelMixin {

    @Redirect(method = "applyNewSpeed", require = 0, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean camafy$coastingFlywheelYields(Level level, BlockPos pos, boolean drop) {
        KineticBlockEntity self = (KineticBlockEntity) (Object) this;
        if (CreateFlywheels.on() && self.network != null
                && level.getBlockEntity(BlockPos.of(self.network)) instanceof FlywheelSpin flywheel
                && flywheel.camafy$drivingSpeed() != 0.0f) {
            flywheel.camafy$yield();
            return false;
        }
        return level.destroyBlock(pos, drop);
    }

    @Inject(method = "updateGeneratedRotation", at = @At("RETURN"), require = 0)
    private void camafy$flywheelsTakeOverAfterSpeedChange(CallbackInfo ci) {
        Level level = ((KineticBlockEntity) (Object) this).getLevel();
        if (level != null && !level.isClientSide && CreateFlywheels.on()) CreateFlywheels.takeOverPending();
    }
}
