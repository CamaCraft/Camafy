package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.GenesisSkyClock;
import net.minecraft.core.Registry;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * VS Genesis 0.7's orbits and planet spins turned through a float ({@link GenesisSkyClock}, {@code genesis.preciseSkyClock}):
 * the two {@code rotateY} calls that take {@code (double) ((float) ticks + subticks)} get the same turn worked out in
 * doubles from the long tick. Plain Mixin, by name ({@code @Pseudo}: Genesis isn't needed to compile Camafy), each
 * redirect optional, and applied only with Genesis 0.7.x ({@code CamafyMixinPlugin}). The redirects take the target
 * method's own arguments (the tick and the partial tick) after the call's.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.space.transformProvider.OrbitingTransformProvider", remap = false)
public abstract class GenesisOrbitPrecisionMixin {
    @Shadow(remap = false)
    @Final
    private double orbitTime;

    @Shadow(remap = false)
    @Final
    private double dayLength;

    /** The planet's spin: one turn per rotational period, the other way round (Genesis' {@code -2 pi}). */
    @Redirect(method = "getRotation", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lorg/joml/Quaterniond;rotateY(D)Lorg/joml/Quaterniond;", remap = false))
    private Quaterniond camafy$preciseSpin(Quaterniond rotation, double lossy, long ticks, float subticks, Registry<?> registry) {
        if (!GenesisSkyClock.precise()) return rotation.rotateY(lossy);
        double rotationalPeriod = orbitTime / (orbitTime / dayLength - 1.0D);
        return rotation.rotateY(GenesisSkyClock.angle(ticks, subticks, rotationalPeriod, -1D));
    }

    /** The orbit: one turn per year ({@code (int) orbitTime} ticks); only the first rotateY is the clock's. */
    @Redirect(method = "getPosition", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lorg/joml/Vector3d;rotateY(D)Lorg/joml/Vector3d;", ordinal = 0, remap = false))
    private Vector3d camafy$preciseOrbit(Vector3d position, double lossy, long ticks, float subticks, Registry<?> registry) {
        if (!GenesisSkyClock.precise()) return position.rotateY(lossy);
        int yearLength = (int) orbitTime;
        if (yearLength <= 0) return position.rotateY(lossy);
        return position.rotateY(GenesisSkyClock.angle(ticks, subticks, yearLength, 1D));
    }
}
