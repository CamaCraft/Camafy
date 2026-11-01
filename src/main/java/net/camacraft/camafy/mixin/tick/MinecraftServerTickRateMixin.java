package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.compat.vs.impl.VsTickRate;
import net.camacraft.camafy.tick.ServerTickRateManager;
import net.camacraft.camafy.tick.TickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * 1.20.3's tick rate in 1.20.1's server loop, which is left as it is (its catch-up, its task draining between ticks,
 * Forge's hooks and every other mod's injections stay), and without touching any of its constants: Citadel modifies
 * the same {@code 50} milliseconds a tick, and two constant modifiers on one constant are a startup crash for the
 * one applied second (the owner's main pack, 2026-10-27). So: the server carries the {@link ServerTickRateManager};
 * each loop iteration's head runs 1.20.3's sprint check and works out this tick's length ({@link
 * TickRates#beginLoopIteration}) and moves the next tick time by that length less the 50 vanilla is about to add (a
 * sprint tick sets it to now, as 1.20.3 does); the delayed-task deadline vanilla sets to 50 ms ahead is set again to
 * the tick's length ahead (a sprint tick: now, so the loop waits for nothing); a sprint tick hands {@code tickServer}
 * 1.20.3's {@code () -> false} and charges its time to the sprint after the wait; and every tick starts with the
 * manager's {@code tick()}. The "Can't keep up!" thresholds stay vanilla's (a sprint tick never trips them: its next
 * tick time is now), and so does the autosave's 6000 ticks (1.20.3 counts 300 seconds at the rate; the constant is
 * left alone for the same reason). Task polling through a sprint is {@link MinecraftServerSprintPollMixin}.
 *
 * @since 0.1.57
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerTickRateMixin implements TickRates.Holder {
    @Shadow protected long nextTickTime;
    @Shadow private long lastOverloadWarning;
    @Shadow private long delayedTasksMaxNextTickTime;

    @Unique
    private ServerTickRateManager camafy$tickRateManager;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void camafy$makeTickRateManager(CallbackInfo ci) {
        camafy$tickRateManager = new ServerTickRateManager((MinecraftServer) (Object) this);
        VsTickRate.serverStarting();
    }

    @Override
    public TickRateManager camafy$tickRateManager() {
        ServerTickRateManager manager = camafy$tickRateManager;
        if (manager == null) camafy$tickRateManager = manager = new ServerTickRateManager((MinecraftServer) (Object) this);
        return manager;
    }

    @Unique
    private ServerTickRateManager camafy$manager() {
        return (ServerTickRateManager) camafy$tickRateManager();
    }

    /**
     * The head of every loop iteration, before {@code long i = Util.getMillis() - this.nextTickTime}. Vanilla then adds
     * 50 to the next tick time: it is moved here by the tick's length less 50, so the sum is the length; a sprint
     * tick's lands on now.
     */
    @Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;getMillis()J", ordinal = 1))
    private void camafy$loopHead(CallbackInfo ci) {
        ServerTickRateManager manager = camafy$manager();
        if (TickRates.beginLoopIteration((MinecraftServer) (Object) this, manager)) {
            long now = Util.getMillis();
            nextTickTime = now - 50L;
            lastOverloadWarning = now;
        } else {
            nextTickTime += manager.loopTickMillis() - 50L;
        }
    }

    @ModifyArg(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;tickServer(Ljava/util/function/BooleanSupplier;)V"))
    private BooleanSupplier camafy$sprintTickHasNoTime(BooleanSupplier haveTime) {
        return camafy$manager().loopSprintTick() ? () -> false : haveTime;
    }

    /** Just before the wait: the delayed-task deadline, which vanilla put 50 ms ahead, is the tick's length ahead (1.20.3's {@code getNanos() + tickLength}). */
    @Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;waitUntilNextTick()V"))
    private void camafy$beforeWait(CallbackInfo ci) {
        delayedTasksMaxNextTickTime = Math.max(Util.getMillis() + camafy$manager().loopTickMillis(), nextTickTime);
    }

    @Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;waitUntilNextTick()V", shift = At.Shift.AFTER))
    private void camafy$afterWait(CallbackInfo ci) {
        ServerTickRateManager manager = camafy$manager();
        if (manager.loopSprintTick()) manager.endTickWork();
    }

    @Inject(method = "tickServer", at = @At("HEAD"))
    private void camafy$tickStarted(BooleanSupplier haveTime, CallbackInfo ci) {
        camafy$tickRateManager().tick();
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void camafy$stopping(CallbackInfo ci) {
        VsTickRate.serverStopping();
    }
}
