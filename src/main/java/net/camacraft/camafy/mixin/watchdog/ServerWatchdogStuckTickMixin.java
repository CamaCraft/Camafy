package net.camacraft.camafy.mixin.watchdog;

import net.camacraft.camafy.watchdog.StuckTickWatch;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.ServerWatchdog;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The watchdog holds the clock against the later of the server's schedule and the start of the tick in hand
 * ({@link StuckTickWatch}, patch {@code watchdog_stuck_tick_only}): the value it has just read from
 * {@code getNextTickTime()} is passed through, so its comparison, its sleep until the earliest moment a tick could be
 * overdue, its report and its shutdown are vanilla's own. A variable modifier, not a redirect of the call: it stacks
 * with any other mod's.
 *
 * @since 0.1.154
 */
@Mixin(ServerWatchdog.class)
public abstract class ServerWatchdogStuckTickMixin {
    @Shadow @Final private DedicatedServer server;
    @Shadow @Final private long maxTickTime;

    @ModifyVariable(method = "run()V", ordinal = 0,
            at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/server/dedicated/DedicatedServer;getNextTickTime()J"))
    private long camafy$tickInHand(long nextTickTime) {
        return StuckTickWatch.reference(server, nextTickTime, maxTickTime);
    }
}
