package net.camacraft.camafy.mixin.network;

import net.camacraft.camafy.network.ServerboundLimits;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A connection's "packets a second" are counted per 20 ticks of the game loop that owns it ({@code tickSecond}), and
 * {@code rate-limit} in server.properties kicks by that figure. When the server thread freezes, the packets of the
 * whole freeze land in one such "second": a client sending 64 a second through a 36 s freeze was kicked at 713
 * (2026-11-12). Before the game averages them, the two counters are brought back to one second by the clock when the
 * 20 ticks took longer than a second and a half ({@code [network] rateLimitByTheClock}). Plain injection at the head;
 * nothing is cancelled.
 */
@Mixin(Connection.class)
public abstract class ConnectionRateClockMixin {

    @Shadow
    private int receivedPackets;

    @Shadow
    private int sentPackets;

    @Unique
    private long camafy$lastSecondNanos;

    @Inject(method = "tickSecond", at = @At("HEAD"))
    private void camafy$packetsPerSecondByTheClock(CallbackInfo ci) {
        long now = System.nanoTime();
        long last = camafy$lastSecondNanos;
        camafy$lastSecondNanos = now;
        if (last == 0L) return;
        long millis = (now - last) / 1_000_000L;
        if (millis <= 1500L || !ServerboundLimits.rateByTheClock()) return;
        receivedPackets = (int) (receivedPackets * 1000L / millis);
        sentPackets = (int) (sentPackets * 1000L / millis);
    }
}
