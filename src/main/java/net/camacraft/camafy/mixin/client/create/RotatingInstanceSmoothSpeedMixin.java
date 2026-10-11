package net.camacraft.camafy.mixin.client.create;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.RotatingInstance;
import net.camacraft.camafy.client.create.SmoothKineticSpeeds;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Each turning part Create draws with Flywheel takes its network's shift from {@link SmoothKineticSpeeds}, so a speed
 * change goes on from the angle it was at ({@code render.smoothKineticSpeedChanges}; Create 6.0.x only). Plain Mixin,
 * client.
 */
@Mixin(value = RotatingInstance.class, remap = false)
public abstract class RotatingInstanceSmoothSpeedMixin {

    @Inject(method = "setup(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;Lnet/minecraft/core/Direction$Axis;F)Lcom/simibubi/create/content/kinetics/base/RotatingInstance;",
            at = @At("RETURN"), require = 0)
    private void camafy$keepAngle(KineticBlockEntity be, Direction.Axis axis, float speed,
                                  CallbackInfoReturnable<RotatingInstance> cir) {
        if (be.getLevel() == null) return;
        RotatingInstance self = (RotatingInstance) (Object) this;
        float phase = SmoothKineticSpeeds.phase(be.getLevel(), be.network, speed * RotatingInstance.SPEED_MULTIPLIER);
        if (phase != 0.0f) self.rotationOffset += phase;
    }
}
