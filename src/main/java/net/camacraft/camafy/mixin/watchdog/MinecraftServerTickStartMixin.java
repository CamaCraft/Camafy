package net.camacraft.camafy.mixin.watchdog;

import net.camacraft.camafy.watchdog.StuckTickWatch;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * Notes when each server tick begins, for the watchdog ({@link StuckTickWatch}, patch
 * {@code watchdog_stuck_tick_only}). One volatile write and one comparison a tick; the tick loop itself is not
 * touched.
 *
 * @since 0.1.154
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerTickStartMixin implements StuckTickWatch.Holder {
    @Shadow protected long nextTickTime;

    @Unique
    private volatile long camafy$tickStartedMillis;

    @Inject(method = "tickServer(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"))
    private void camafy$noteTickStart(BooleanSupplier haveTime, CallbackInfo ci) {
        long now = Util.getMillis();
        camafy$tickStartedMillis = now;
        StuckTickWatch.tickStarted(now, nextTickTime);
    }

    @Override
    public long camafy$tickStartedMillis() {
        return camafy$tickStartedMillis;
    }
}
