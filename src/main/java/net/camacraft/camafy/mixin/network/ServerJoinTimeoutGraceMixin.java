package net.camacraft.camafy.mixin.network;

import io.netty.channel.Channel;
import io.netty.handler.timeout.ReadTimeoutHandler;
import net.camacraft.camafy.network.ServerboundLimits;
import net.minecraft.Util;
import net.minecraft.network.Connection;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A client that has just joined is busy on its main thread and silent: JEI and the pack's other mods load there when the
 * recipes arrive (12 to 19 s on a first join in the main pack, 31 to 52 s after a dozen rejoins in one game session,
 * 2026-11-12). The game drops a connection that sends nothing for 30 s (the read timeout) or leaves a keep-alive
 * unanswered for 15 s, so such a client is kicked "Timed out" while it loads. For {@code [network]
 * joinTimeoutGraceSeconds} after a join the keep-alive check is put off while one is pending and the connection's read
 * timeout is the grace; after it the game's own values hold again. Plain injection at the head of the tick; nothing is
 * cancelled, and a connection without a read timeout (single player's local channel) is left alone.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerJoinTimeoutGraceMixin {

    @Shadow
    @Final
    public Connection connection;

    @Shadow
    private long keepAliveTime;

    @Shadow
    private boolean keepAlivePending;

    @Unique
    private long camafy$joinedMillis;

    /** 0 not looked at yet, 1 the grace's read timeout is in place, 2 the game's own is back (or was never changed). */
    @Unique
    private int camafy$graceState;

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void camafy$waitForAJoiningClient(CallbackInfo ci) {
        if (camafy$graceState == 2) return;
        long now = Util.getMillis();
        if (camafy$graceState == 0) {
            camafy$joinedMillis = now;
            int grace = ServerboundLimits.joinGraceSeconds();
            if (grace <= 30 || !camafy$readTimeout(grace)) {
                camafy$graceState = 2;
                return;
            }
            camafy$graceState = 1;
        }
        if (now - camafy$joinedMillis > ServerboundLimits.joinGraceSeconds() * 1000L) {
            camafy$readTimeout(30);
            camafy$graceState = 2;
            return;
        }
        // The game kicks when a keep-alive is still unanswered 15 s after it was sent: keep that moment ahead.
        if (keepAlivePending && now - keepAliveTime >= 10_000L) keepAliveTime = now - 5_000L;
    }

    /** Puts a read timeout of {@code seconds} where the connection has one; false where it has none. */
    @Unique
    private boolean camafy$readTimeout(int seconds) {
        try {
            Channel channel = connection.channel();
            if (channel == null || channel.pipeline().get("timeout") == null) return false;
            channel.pipeline().replace("timeout", "timeout", new ReadTimeoutHandler(seconds));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
