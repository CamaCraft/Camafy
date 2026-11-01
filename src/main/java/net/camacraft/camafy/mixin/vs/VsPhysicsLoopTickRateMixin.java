package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.VsTickRate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Valkyrien Skies 2.4.11's physics loop (its background task, shaded as {@code FM}) under {@code /tick}
 * (compat.vs.impl.VsTickRate): in its synchronized branch the physics ticks a game tick come from VsTickRate, each
 * physics tick it is about to run goes through VsTickRate (skipped while the game's elements stand still, the
 * handshake with the game kept), and one wake-up is offered for a thread left waiting for a game signal that no
 * longer comes once the mode is read off ({@code d} the ticks run this game tick, {@code e} the lock, {@code g} the
 * condition the game signals at each tick's start).
 *
 * <p>Only applied with VS 2.4.11 ({@code CamafyMixinPlugin}); a VS class, so nothing is remapped.
 *
 * @since 0.1.57
 */
@Mixin(targets = "org.valkyrienskies.core.impl.shadow.FM", remap = false)
public abstract class VsPhysicsLoopTickRateMixin implements VsTickRate.PhysicsLoopAccess {
    @Shadow(remap = false) volatile int d;
    @Shadow(remap = false) @Final ReentrantLock e;
    @Shadow(remap = false) @Final Condition g;

    @Inject(method = "<init>(Lorg/valkyrienskies/core/impl/shadow/FQ;I)V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$made(CallbackInfo ci) {
        VsTickRate.loopMade(this);
    }

    @Redirect(method = "run", at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/impl/config/VSCoreConfig$Server$PhysicsThreadSettings;getPhysicsTicksPerGameTick()I"), remap = false, require = 0)
    private int camafy$physicsTicksPerGameTick(@Coerce Object settings) {
        return VsTickRate.physicsTicksPerGameTick(settings);
    }

    @Redirect(method = "run", at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/impl/shadow/FQ;a(D)V"), remap = false, require = 0)
    private void camafy$tickPhysics(@Coerce Object pipeline, double timeStep) {
        VsTickRate.tickPhysics((VsTickRate.PipelineAccess) pipeline, timeStep);
    }

    @Override
    public void camafy$wake() {
        e.lock();
        try {
            d = 0;
            g.signal();
        } finally {
            e.unlock();
        }
    }
}
