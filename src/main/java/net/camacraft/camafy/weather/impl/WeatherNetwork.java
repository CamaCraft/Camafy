package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;

/**
 * Camafy's one network channel, {@code camafy:weather}: weather cells, server to client. Optional on
 * both sides, so vanilla clients can still join a server with Camafy (Game Start, Lively Lighting),
 * and Camafy clients can join servers without it; the server only sends to clients that have it.
 */
public final class WeatherNetwork {
    /**
     * "2" since 0.1.16: a cell's radius rate travels with it, and the atmospheric influences are sent. "3" since 0.1.60:
     * a cell's strength target and rate, and its profile's precipitation and ambience floors.
     */
    public static final String PROTOCOL = "3";
    public static final CamafyChannel CHANNEL = CamafyChannel.createOptional(Camafy.id("weather"), PROTOCOL);

    private WeatherNetwork() {}

    /** Called once from Camafy's mod constructor. */
    public static void register() {
        CHANNEL.clientbound(CellSyncPacket.class, CellSyncPacket::encode, CellSyncPacket::decode, CellSyncPacket::handle);
        CHANNEL.clientbound(InfluenceSyncPacket.class, InfluenceSyncPacket::encode, InfluenceSyncPacket::decode, InfluenceSyncPacket::handle);
    }
}
