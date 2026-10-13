package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Create's own speed hand-off from one kinetic block to the next ({@code RotationPropagator.getConveyedSpeed}, gear
 * ratios and speed controllers included), for real flywheels setting the speeds of what they turn exactly as Create's
 * propagation would ({@code FlywheelBlockEntityMixin}; Create 6.0.x only). Plain Mixin.
 */
@Mixin(value = RotationPropagator.class, remap = false)
public interface RotationPropagatorAccessor {

    @Invoker("getConveyedSpeed")
    static float camafy$conveyed(KineticBlockEntity from, KineticBlockEntity to) {
        throw new AssertionError();
    }
}
