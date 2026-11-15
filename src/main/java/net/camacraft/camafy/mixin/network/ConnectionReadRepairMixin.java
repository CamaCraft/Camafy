package net.camacraft.camafy.mixin.network;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A login that connects and then hears nothing ("Timed out" after half a minute, the server having sent its handshake).
 *
 * <p>A connection switches reading off on the sending thread when a packet changes the protocol, and on again from the
 * channel's own thread once the protocol is set. Netty takes the read interest off the socket with a task of its own,
 * queued when reading is switched off from another thread. At a connect three things meet: the channel going active
 * (which queues "reading on"), the connecting thread sending the login's first packets (which switches reading off and
 * queues "take the read interest off"), and the send itself (which queues "reading on" again). When the first "reading
 * on" runs between the switch and its queued task, the read interest is set and then taken off, and the second "reading
 * on" finds reading already on and does nothing: the channel is open, set to read, and never reads. It needs the two
 * threads to meet within a few microseconds, so it shows as a login that fails now and then, mostly a rejoin.
 *
 * <p>After every protocol change one more task is queued behind the game's own: where the channel is active and set to
 * read, ask for a read. Asking twice is harmless (Netty only makes sure the interest is set). Plain injection at the
 * tail, nothing cancelled. {@code -Dcamafy.loginReadRepair=false} leaves the game's order as it is.
 */
@Mixin(Connection.class)
public abstract class ConnectionReadRepairMixin {

    @Unique
    private static final boolean CAMAFY$REPAIR = !"false".equalsIgnoreCase(System.getProperty("camafy.loginReadRepair"));

    @Shadow
    private Channel channel;

    @Inject(method = "setProtocol(Lnet/minecraft/network/ConnectionProtocol;)V", at = @At("TAIL"))
    private void camafy$readOnceReadingIsOn(ConnectionProtocol protocol, CallbackInfo ci) {
        Channel ch = channel;
        if (!CAMAFY$REPAIR || ch == null) return;
        ch.eventLoop().execute(() -> {
            if (ch.isActive() && ch.config().isAutoRead()) ch.read();
        });
    }
}
