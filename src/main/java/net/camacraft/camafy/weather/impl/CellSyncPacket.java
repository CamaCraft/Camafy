package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Server to client: the cells near a player that are new or changed, the ones gone or out of
 * range, and whether cells stand still ({@code doWeatherCycle} off). {@code reset} replaces
 * everything the client had (login, respawn, dimension change).
 */
public record CellSyncPacket(ResourceLocation dimension, boolean reset, boolean frozen, List<CellState> upserts, long[] removals) {
    /** Handles the packet on the client; installed by Camafy's client setup so this class names no client code. */
    public static volatile Consumer<CellSyncPacket> clientHandler = packet -> {};

    public void encode(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeBoolean(reset);
        buf.writeBoolean(frozen);
        buf.writeVarInt(upserts.size());
        for (CellState s : upserts) s.write(buf);
        buf.writeLongArray(removals);
    }

    public static CellSyncPacket decode(FriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        boolean reset = buf.readBoolean();
        boolean frozen = buf.readBoolean();
        int n = buf.readVarInt();
        if (n < 0 || n > 65536) throw new IllegalArgumentException("Too many weather cells in one packet: " + n);
        List<CellState> upserts = new ArrayList<>(n);
        for (int i = 0; i < n; i++) upserts.add(CellState.read(buf));
        return new CellSyncPacket(dimension, reset, frozen, upserts, buf.readLongArray());
    }

    public static void handle(CellSyncPacket packet, Supplier<NetworkEvent.Context> ctx) {
        Packets.handleClient(ctx, () -> () -> clientHandler.accept(packet));
    }
}
