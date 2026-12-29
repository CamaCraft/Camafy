package net.camacraft.camafy.mixin.vs;

import io.netty.buffer.ByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraftforge.common.util.LogicalSidedProvider;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.valkyrienskies.core.internal.hooks.VsiCoreHooksIn;
import org.valkyrienskies.core.internal.world.VsiPlayer;

/**
 * Valkyrien Skies 2.4.11 handles the packets it receives on the network thread: its Forge channel calls the core's
 * {@code onReceiveServer} and {@code onReceiveClient} straight from Forge's dispatch and never hands the work to the
 * game, as vanilla's packets and every channel with {@code enqueueWork} do (patch {@code vs_packets_on_game_threads}).
 * One of the handlers, {@code PacketPlayerShipMotion}'s, calls {@code ServerPlayer.setPos} once a tick for every player
 * on a ship. That moves the player between the level's entity sections while the server thread may be walking the same
 * lists for any {@code Level.getEntities}, which then throws a {@code ConcurrentModificationException}: the server
 * stops with "Ticking entity", and the mod that asked is the one in the report. The client's handler for an entity on
 * a ship does the same between the client level's sections.
 *
 * <p>Here both sides hand the packet to their game thread, in the order the packets came in. The buffer is kept alive
 * until the handler has run.
 *
 * <p>The target is the Kotlin lambda Valkyrien Skies compiled its consumer to, so this applies to that build only
 * ({@code CamafyMixinPlugin}). Gravity Unbound up to 2.0.0.14 has the same two redirects: at a priority below 1000 and
 * with nothing required, these are the ones Mixin leaves out beside them.
 */
@Mixin(targets = "org.valkyrienskies.mod.forge.common.VSForgeNetworking", remap = false, priority = 900)
public abstract class VsPacketsOnGameThreadsMixin {
    @Redirect(method = "registerPacketHandlers$lambda$3", at = @At(value = "INVOKE", target =
            "Lorg/valkyrienskies/core/internal/hooks/VsiCoreHooksIn;onReceiveServer(Lio/netty/buffer/ByteBuf;Lorg/valkyrienskies/core/internal/world/VsiPlayer;)V"),
            remap = false, require = 0)
    private static void camafy$onTheServerThread(VsiCoreHooksIn hooks, ByteBuf packet, VsiPlayer sender) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.isSameThread()) {
            hooks.onReceiveServer(packet, sender);
            return;
        }
        packet.retain();
        server.execute(() -> {
            try {
                hooks.onReceiveServer(packet, sender);
            } finally {
                packet.release();
            }
        });
    }

    /** Only a client gets here: the branch for a packet without a sender. */
    @Redirect(method = "registerPacketHandlers$lambda$3", at = @At(value = "INVOKE", target =
            "Lorg/valkyrienskies/core/internal/hooks/VsiCoreHooksIn;onReceiveClient(Lio/netty/buffer/ByteBuf;)V"),
            remap = false, require = 0)
    private static void camafy$onTheClientThread(VsiCoreHooksIn hooks, ByteBuf packet) {
        BlockableEventLoop<?> client = LogicalSidedProvider.WORKQUEUE.get(LogicalSide.CLIENT);
        if (client == null || client.isSameThread()) {
            hooks.onReceiveClient(packet);
            return;
        }
        packet.retain();
        client.execute(() -> {
            try {
                hooks.onReceiveClient(packet);
            } finally {
                packet.release();
            }
        });
    }
}
