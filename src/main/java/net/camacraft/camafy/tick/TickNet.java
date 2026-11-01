package net.camacraft.camafy.tick;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:tick}: 1.20.3's two ticking packets. {@link State} ({@code ClientboundTickingStatePacket}: the rate
 * and whether the game is frozen) goes to every client when either changes and to each player as they join, respawn
 * or change worlds; {@link Step} ({@code ClientboundTickingStepPacket}: the ticks a step still has to run) when a
 * step starts or stops. Optional on both sides: a client without it runs at 20 a second and ticks everything, as
 * a 1.20.3 server with an older client would not, but nothing breaks.
 *
 * @since 0.1.57
 */
public final class TickNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("tick"), "1");

    /** 1.20.3's {@code ClientboundTickingStatePacket}. */
    public record State(float tickRate, boolean isFrozen) {
        static void encode(State msg, FriendlyByteBuf buf) {
            buf.writeFloat(msg.tickRate);
            buf.writeBoolean(msg.isFrozen);
        }

        static State decode(FriendlyByteBuf buf) {
            return new State(buf.readFloat(), buf.readBoolean());
        }

        static void handle(State msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> net.camacraft.camafy.client.tick.ClientTickRates.handleState(msg.tickRate, msg.isFrozen));
            ctx.get().setPacketHandled(true);
        }
    }

    /** 1.20.3's {@code ClientboundTickingStepPacket}. */
    public record Step(int tickSteps) {
        static void encode(Step msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.tickSteps);
        }

        static Step decode(FriendlyByteBuf buf) {
            return new Step(buf.readVarInt());
        }

        static void handle(Step msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> net.camacraft.camafy.client.tick.ClientTickRates.handleStep(msg.tickSteps));
            ctx.get().setPacketHandled(true);
        }
    }

    private TickNet() {
    }

    public static void init() {
        NET.clientbound(State.class, State::encode, State::decode, State::handle);
        NET.clientbound(Step.class, Step::encode, Step::decode, Step::handle);
    }

    static void sendState(ServerPlayer player, ServerTickRateManager manager) {
        if (NET.hasChannel(player)) NET.toPlayer(player, new State(manager.tickrate(), manager.isFrozen()));
    }

    static void sendStep(ServerPlayer player, ServerTickRateManager manager) {
        if (NET.hasChannel(player)) NET.toPlayer(player, new Step(manager.frozenTicksToRun()));
    }

    static void broadcastState(MinecraftServer server, ServerTickRateManager manager) {
        if (server.getPlayerList() == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) sendState(player, manager);
    }

    static void broadcastStep(MinecraftServer server, ServerTickRateManager manager) {
        if (server.getPlayerList() == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) sendStep(player, manager);
    }
}
