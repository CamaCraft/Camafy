package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * Create's own speed hand-off from one kinetic block to the next ({@code RotationPropagator.getConveyedSpeed}, gear
 * ratios and speed controllers included) and its list of a block's connected neighbours, for real flywheels setting the
 * speeds of what they turn exactly as Create's propagation would ({@code FlywheelBlockEntityMixin}; Create 6.0.x only).
 * Plain Mixin.
 */
@Mixin(value = RotationPropagator.class, remap = false)
public interface RotationPropagatorAccessor {

    @Invoker("getConveyedSpeed")
    static float camafy$conveyed(KineticBlockEntity from, KineticBlockEntity to) {
        throw new AssertionError();
    }

    /** The kinetic blocks {@code be} is connected to (shafts, gears, belts: whatever Create would propagate to). */
    @Invoker("getConnectedNeighbours")
    static List<KineticBlockEntity> camafy$connectedNeighbours(KineticBlockEntity be) {
        throw new AssertionError();
    }
}
