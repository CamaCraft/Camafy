package net.camacraft.camafy.season.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:seasons}: a world's place in its year to the clients in it, once a second while it moves and as a
 * player joins, respawns or changes worlds. Optional on both sides.
 *
 * @since 0.1.59
 */
public final class SeasonNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("seasons"), "1");

    /** A world's season: {@code yearTicks} 0 for a world without seasons. */
    public record State(ResourceKey<Level> dimension, long yearTicks, long position, boolean advancing) {
        static void encode(State msg, FriendlyByteBuf buf) {
            buf.writeResourceKey(msg.dimension);
            buf.writeVarLong(msg.yearTicks);
            buf.writeVarLong(msg.position);
            buf.writeBoolean(msg.advancing);
        }

        static State decode(FriendlyByteBuf buf) {
            return new State(buf.readResourceKey(Registries.DIMENSION), buf.readVarLong(), buf.readVarLong(), buf.readBoolean());
        }

        static void handle(State msg, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> net.camacraft.camafy.client.season.ClientSeasons.handle(msg.dimension, msg.yearTicks, msg.position, msg.advancing));
            ctx.get().setPacketHandled(true);
        }
    }

    private SeasonNet() {
    }

    static void init() {
        NET.clientbound(State.class, State::encode, State::decode, State::handle);
    }

    static void send(ServerPlayer player, ServerLevel level, long yearTicks, long position, boolean advancing) {
        if (NET.hasChannel(player)) NET.toPlayer(player, new State(level.dimension(), yearTicks, position, advancing));
    }

    static void sendNone(ServerPlayer player, ServerLevel level) {
        if (NET.hasChannel(player)) NET.toPlayer(player, new State(level.dimension(), 0L, 0L, false));
    }

    static void broadcast(ServerLevel level, long yearTicks, long position, boolean advancing) {
        for (ServerPlayer player : level.players()) send(player, level, yearTicks, position, advancing);
    }
}
