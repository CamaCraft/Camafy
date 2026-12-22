package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JEI's start runs beside the game ({@link JeiBeside}), and its stop ends and cleans up one that is under way. */
@Pseudo
@Mixin(targets = "mezz.jei.library.startup.JeiStarter", remap = false, priority = 900)
public abstract class JeiStarterBesideMixin implements JeiBeside.Starter {
    @Shadow(remap = false)
    private boolean running;

    @Shadow(remap = false)
    public abstract void start();

    @Shadow(remap = false)
    public abstract void stop();

    @Inject(method = "start()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$beside(CallbackInfo ci) {
        if (!running && JeiBeside.take(this)) ci.cancel();
    }

    @Inject(method = "stop()V", at = @At("HEAD"), remap = false)
    private void camafy$endStart(CallbackInfo ci) {
        if (JeiBeside.stopped()) running = true; // JEI cleans up only after a start that got to its end
    }

    @Override
    public void camafy$startNow() {
        start();
    }

    @Override
    public void camafy$dropStarted() {
        running = true;
        stop();
    }
}
