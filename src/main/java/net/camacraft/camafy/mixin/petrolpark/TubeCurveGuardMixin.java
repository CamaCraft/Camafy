package net.camacraft.camafy.mixin.petrolpark;

import net.camacraft.camafy.compat.petrolpark.TubeGuard;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Patch {@code pneumatic_tube_guard}: a curve has an end, whatever it runs between ({@link TubeGuard}). */
@Pseudo
@Mixin(targets = "com.petrolpark.util.ClampedCubicSpline", remap = false)
public abstract class TubeCurveGuardMixin {
    @Shadow(remap = false)
    protected List<Vec3> controlPoints;

    @Inject(method = "recalculate", at = @At("HEAD"), require = 0, remap = false)
    private void camafy$theCurveJustRead(CallbackInfo ci) {
        TubeGuard.curve(controlPoints);
    }

    @ModifyVariable(method = "recalculate", at = @At("STORE"), name = "pointCount", require = 0, remap = false)
    private int camafy$noEndlessCurve(int places) {
        return TubeGuard.places(places);
    }
}
