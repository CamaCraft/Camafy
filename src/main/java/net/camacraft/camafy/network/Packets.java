package net.camacraft.camafy.network;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Message-handler boilerplate: hop to the main thread, find the sender, mark the packet handled.
 * <pre>{@code
 * public static void handle(ThrowMessage msg, Supplier<NetworkEvent.Context> ctx) {
 *     Packets.handleServer(ctx, player -> ServerThrowManager.onThrow(player, msg));
 * }
 * public static void handle(SyncMessage msg, Supplier<NetworkEvent.Context> ctx) {
 *     Packets.handleClient(ctx, () -> () -> ClientHandlers.onSync(msg));
 * }
 * }</pre>
 */
public final class Packets {
    private Packets() {}

    /** Runs {@code action} on the server thread with the sending player (skipped if there is none). */
    public static void handleServer(Supplier<NetworkEvent.Context> ctx, Consumer<ServerPlayer> action) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer sender = context.getSender();
            if (sender != null) action.accept(sender);
        });
        context.setPacketHandled(true);
    }

    /**
     * Runs the client action on the client thread. The double supplier keeps client-only classes
     * out of the handler's own bytecode, so the message class is still safe to load on a server:
     * pass {@code () -> () -> ClientHandlers.onSync(msg)} where {@code ClientHandlers} is a
     * client-only class.
     */
    public static void handleClient(Supplier<NetworkEvent.Context> ctx, Supplier<Runnable> clientAction) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, clientAction));
        context.setPacketHandled(true);
    }

    /** Runs {@code action} on the receiving side's main thread, whichever side that is. */
    public static void handleEither(Supplier<NetworkEvent.Context> ctx, Runnable action) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(action);
        context.setPacketHandled(true);
    }
}
