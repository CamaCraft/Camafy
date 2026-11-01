package net.camacraft.camafy.mixin.client.camera;

import net.camacraft.camafy.client.camera.FluidInCamera;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@link Camera#getFluidInCamera()} answered once per camera state while a level is drawn ({@link FluidInCamera},
 * {@code render.fluidInCameraOncePerFrame}). Priority 2000: applied after other mods' injections into the method, so the
 * answer kept at its returns is the one they leave (none in the owner's packs inject there: Clockwork and Valkyrien Skies
 * wrap its block reads, which run inside, and VS's sealed-area grace wraps the whole method, which runs outside).
 * Vivecraft's {@code XRCamera} overrides the method with a null-level check and calls this one, so its camera is covered.
 */
@Mixin(value = Camera.class, priority = 2000)
public abstract class CameraFluidOncePerFrameMixin {
    @Shadow
    private boolean initialized;
    @Shadow
    private BlockGetter level;
    @Shadow
    private Vec3 position;
    @Shadow
    @Final
    private BlockPos.MutableBlockPos blockPosition;
    @Shadow
    @Final
    private Vector3f forwards;
    @Shadow
    @Final
    private Vector3f up;
    @Shadow
    @Final
    private Vector3f left;

    @Unique
    private final FluidInCamera.Entry camafy$fluidEntry = new FluidInCamera.Entry();

    @Inject(method = "getFluidInCamera", at = @At("HEAD"), cancellable = true)
    private void camafy$fluidOncePerFrame(CallbackInfoReturnable<FogType> cir) {
        FogType kept = FluidInCamera.lookup(camafy$fluidEntry, (Camera) (Object) this, initialized, level, position, blockPosition, forwards, up, left);
        if (kept != null) cir.setReturnValue(kept);
    }

    @Inject(method = "getFluidInCamera", at = @At("RETURN"))
    private void camafy$keepFluid(CallbackInfoReturnable<FogType> cir) {
        FluidInCamera.store(camafy$fluidEntry, cir.getReturnValue());
    }
}
