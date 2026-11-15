package net.camacraft.camafy.mixin.pingwheel;

import net.camacraft.camafy.compat.pingwheel.Pings;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A ping of a player a host has a say over is delivered by Camafy to the host's audience ({@link Pings}): Ping Wheel
 * 1.12's {@code ServerCore.onPingLocation(MinecraftServer, ServerPlayer, PingLocationC2SPacket)} is where its server
 * picks who gets a ping (on the server thread). Plain Mixin, by name ({@code @Pseudo}), the packet taken as an
 * {@code Object}, optional; applied only with Ping Wheel and not with {@code -Dcamafy.pingWheelRouting=false}
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "nx.pingwheel.common.core.ServerCore", remap = false)
public abstract class ServerCorePingMixin {

    @Inject(method = "onPingLocation", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$route(MinecraftServer server, ServerPlayer player, @Coerce Object packet, CallbackInfo ci) {
        if (Pings.pinged(server, player, packet)) ci.cancel();
    }
}
