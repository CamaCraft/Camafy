package net.camacraft.camafy.mixin.network;

import io.netty.channel.Channel;
import net.camacraft.camafy.network.ServerboundLimits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every connection a server accepts over the network gets {@link ServerboundLimits}' handler as its channel is set up,
 * before it has sent anything (0.1.89). The target is the channel initializer of the server's TCP listener; the one
 * for the local channel of a single-player game is left alone. An inject at the method's end: it stacks with any other
 * mod's, and a pack where the initializer looks different goes without the handler rather than failing to start.
 */
@Mixin(targets = "net.minecraft.server.network.ServerConnectionListener$1")
public abstract class ServerConnectionListenerLimitsMixin {
    @Inject(method = "initChannel(Lio/netty/channel/Channel;)V", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$serverboundLimits(Channel channel, CallbackInfo ci) {
        ServerboundLimits.install(channel);
    }
}
