package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import net.minecraft.client.Minecraft;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

/**
 * While JEI's start has its turn the game's thread stands still, and JEI's stands in for it: JEI's API, Just Enough
 * Resources and others turn down a call from any other thread. Only the drawing stays the game thread's own
 * ({@code RenderSystem} asks for itself). A plugin that has the game work until something is done doesn't get the game's
 * tasks to do on JEI's thread: it gives its turn back until then.
 */
@Mixin(BlockableEventLoop.class)
public abstract class EventLoopTurnMixin {
    @Inject(method = "isSameThread", at = @At("HEAD"), cancellable = true)
    private void camafy$standsIn(CallbackInfoReturnable<Boolean> cir) {
        if (JeiBeside.onWorker() && (Object) this == Minecraft.getInstance()) cir.setReturnValue(true);
    }

    @Inject(method = "managedBlock", at = @At("HEAD"), cancellable = true)
    private void camafy$theGameDoesIt(BooleanSupplier done, CallbackInfo ci) {
        if (!JeiBeside.onWorker() || (Object) this != Minecraft.getInstance()) return;
        JeiBeside.waitFor(done);
        ci.cancel();
    }
}
