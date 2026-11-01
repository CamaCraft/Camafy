package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.VsTickRate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Valkyrien Skies 2.4.11's pipeline ({@code VSPipelineImpl}, shaded as {@code FQ}) under {@code /tick}
 * (compat.vs.impl.VsTickRate): what it reads from its config as the synchronized-physics mode at every game tick's
 * start, and as the physics ticks a game tick at its end, comes from VsTickRate (the user's values unless the command
 * holds the clockwork); its one-physics-tick method and its synchronized flag are opened for VsTickRate.
 *
 * <p>Only applied with VS 2.4.11 ({@code CamafyMixinPlugin}); a VS class, so nothing is remapped.
 *
 * @since 0.1.57
 */
@Mixin(targets = "org.valkyrienskies.core.impl.shadow.FQ", remap = false)
public abstract class VsPipelineTickRateMixin implements VsTickRate.PipelineAccess {
    /** The synchronized-physics flag the physics thread reads at each loop iteration's top. */
    @Shadow(remap = false) volatile boolean c;

    /** One physics tick of {@code timeStep} seconds (what the physics loop calls). */
    @Shadow(remap = false)
    public abstract void a(double timeStep);

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$made(CallbackInfo ci) {
        VsTickRate.pipelineMade(this);
    }

    @Redirect(method = "preTickGame", at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/impl/config/VSCoreConfig$Server$PhysicsThreadSettings;getSynchronizePhysics()Z"), remap = false, require = 0)
    private boolean camafy$synchronizePhysics(@Coerce Object settings) {
        return VsTickRate.synchronizePhysics(settings);
    }

    @Redirect(method = "postTickGame", at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/impl/config/VSCoreConfig$Server$PhysicsThreadSettings;getPhysicsTicksPerGameTick()I"), remap = false, require = 0)
    private int camafy$physicsTicksPerGameTick(@Coerce Object settings) {
        return VsTickRate.physicsTicksPerGameTick(settings);
    }

    @Override
    public void camafy$tickPhysics(double timeStep) {
        a(timeStep);
    }

    @Override
    public void camafy$leaveSynchronized() {
        c = false;
    }
}
