package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.camacraft.camafy.compat.create.CreateFlywheels;
import net.camacraft.camafy.compat.create.FlywheelSpin;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A generator overrun by a coasting real flywheel ({@link CreateFlywheels}) that is turned the other way: Create pops
 * the generator (a speed conflict); instead the flywheel yields, the generator drives again on its next tick and the
 * flywheel is braked and spun up its way. Create 6.0.x only. Plain Mixin.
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
}
