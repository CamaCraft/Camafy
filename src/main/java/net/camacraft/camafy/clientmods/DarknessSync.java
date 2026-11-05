package net.camacraft.camafy.clientmods;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:darkness}: True Darkness's settings from the server to a client that has the mod, at login. Optional on
 * both sides: a client without Camafy gets nothing, a client with Camafy on a server without it keeps its own settings.
 * Protocol 1 (0.1.74). The client half is {@code client.darkness.DarknessPin}.
 */
public final class DarknessSync {
    /** True Darkness's mod id. */
    public static final String MOD_ID = "darkness";
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("darkness"), "1");
    private static boolean registered;

    private DarknessSync() {
    }

    static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Settings.class, Settings::encode, Settings::decode, Settings::handle);
    }

    /** The server's settings to one player, if their client has the channel. */
    public static void send(ServerPlayer player) {
        if (!NET.hasChannel(player)) return;
        NET.toPlayer(player, ClientModsConfig.darknessSettings());
    }

    /** True Darkness's nine settings, as its darkness.properties names them. */
    public record Settings(boolean darkOverworld, boolean darkDefault, boolean darkNether, double darkNetherFog,
                           boolean darkEnd, double darkEndFog, boolean darkSkyless, boolean ignoreMoonPhase,
                           boolean onlyAffectBlockLight) {
        static void encode(Settings s, FriendlyByteBuf buf) {
            buf.writeBoolean(s.darkOverworld);
            buf.writeBoolean(s.darkDefault);
            buf.writeBoolean(s.darkNether);
            buf.writeDouble(s.darkNetherFog);
            buf.writeBoolean(s.darkEnd);
            buf.writeDouble(s.darkEndFog);
            buf.writeBoolean(s.darkSkyless);
            buf.writeBoolean(s.ignoreMoonPhase);
            buf.writeBoolean(s.onlyAffectBlockLight);
        }

        static Settings decode(FriendlyByteBuf buf) {
            return new Settings(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readDouble(), buf.readBoolean(),
                    buf.readDouble(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean());
        }

        static void handle(Settings s, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.darkness.DarknessPin.onSettings(s));
        }
    }
}
