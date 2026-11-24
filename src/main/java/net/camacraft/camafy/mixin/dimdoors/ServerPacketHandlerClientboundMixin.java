package net.camacraft.camafy.mixin.dimdoors;

import net.camacraft.camafy.compat.dimdoors.DimDoorsPackets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Dimensional Doors' clientbound packets made sendable from a dedicated server (0.1.115, patch
 * {@code dimdoors_packet_direction}; the cause and the repair are in {@link DimDoorsPackets}): at the end of
 * {@code ServerPacketHandler.init()}, where Dimensional Doors registers its serverbound packets on its channel, the
 * clientbound ones the channel lacks get their encoders too (no receiver). Plain Mixin, by name ({@code @Pseudo}),
 * Dimensional Doors 5.4 only (gated in {@code CamafyMixinPlugin}); {@code require = 0}, so a build without the method
 * leaves it out. Does nothing off a dedicated server.
 */
@Pseudo
@Mixin(targets = "org.dimdev.dimdoors.network.ServerPacketHandler", remap = false)
public abstract class ServerPacketHandlerClientboundMixin {
    @Inject(method = "init()V", at = @At("TAIL"), remap = false, require = 0)
    private static void camafy$registerClientbound(CallbackInfo ci) {
        DimDoorsPackets.registerClientbound();
    }
}
