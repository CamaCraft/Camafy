package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.weather.Influences;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: every atmospheric influence source of a dimension (the whole list each time;
 * there are never many). The client keeps them by dimension ({@link ClientInfluences}).
 */
public record InfluenceSyncPacket(ResourceLocation dimension, List<Influences.Source> sources) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeVarInt(sources.size());
        for (Influences.Source s : sources) s.write(buf);
    }

    public static InfluenceSyncPacket decode(FriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        int n = buf.readVarInt();
        if (n < 0 || n > 4096) throw new IllegalArgumentException("Too many influence sources in one packet: " + n);
        List<Influences.Source> sources = new ArrayList<>(n);
        for (int i = 0; i < n; i++) sources.add(Influences.Source.read(buf));
        return new InfluenceSyncPacket(dimension, sources);
    }

    public static void handle(InfluenceSyncPacket packet, Supplier<NetworkEvent.Context> ctx) {
        Packets.handleClient(ctx, () -> () -> ClientInfluences.accept(packet.dimension(), packet.sources()));
    }
}
