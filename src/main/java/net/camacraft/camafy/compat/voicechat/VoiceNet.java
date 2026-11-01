package net.camacraft.camafy.compat.voicechat;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@code camafy:voice}, optional on both sides (a client without Camafy, or without its client part, joins and talks with
 * Simple Voice Chat as always; {@code /teamvoice} does the key's job). Registered only with Simple Voice Chat installed.
 * Since 0.1.65.
 *
 * <ul>
 *   <li>{@link State}, server to client: whether team voice is on here, the player's team as shown on the HUD mark, and
 *       whether {@code /teamvoice} put them in team mode. A Camafy client marks its team packets only after a state
 *       with {@code enabled} (a server without the plugin would pass a marked packet to everyone near).</li>
 *   <li>{@link Mode}, client to server: the client's key turned team voice on or off (held or toggled). It is not what
 *       routes a packet (each packet carries its own mark, so no packet at a key's edge goes the wrong way): the server
 *       keeps it for {@code /teamvoice status}, and an "off" also ends a {@code /teamvoice on}.</li>
 * </ul>
 */
public final class VoiceNet {
    /** Protocol 1: State and Mode as below. */
    public static final CamafyChannel CHANNEL = CamafyChannel.createOptional(Camafy.id("voice"), "1");

    /** The client's handler for {@link State}, set by the client half (a dedicated server never has one). */
    public static volatile Consumer<State> clientHandler;

    private static boolean registered;

    private VoiceNet() {}

    static synchronized void register() {
        if (registered) return;
        registered = true;
        CHANNEL.clientbound(State.class, State::encode, State::decode, State::handle);
        CHANNEL.serverbound(Mode.class, Mode::encode, Mode::decode, Mode::handle);
    }

    /**
     * @param enabled      team voice runs on this server (Simple Voice Chat 2.6 with Camafy's plugin, switch on)
     * @param commandTeam  {@code /teamvoice on} holds this player in team mode
     * @param hasTeam      the player has a team that counts right now
     * @param teamName     its name (empty without one)
     * @param colour       0xRRGGBB
     * @param kind         {@code TeamKind.ordinal()}, -1 without a team
     * @param reach        how far it is heard in blocks; 0 for anywhere
     */
    public record State(boolean enabled, boolean commandTeam, boolean hasTeam, Component teamName, int colour, int kind, float reach) {
        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(enabled);
            buf.writeBoolean(commandTeam);
            buf.writeBoolean(hasTeam);
            buf.writeComponent(teamName);
            buf.writeInt(colour);
            buf.writeByte(kind);
            buf.writeFloat(reach);
        }

        static State decode(FriendlyByteBuf buf) {
            return new State(buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readComponent(), buf.readInt(),
                    buf.readByte(), buf.readFloat());
        }

        static void handle(State msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                Consumer<State> handler = clientHandler;
                if (handler != null) handler.accept(msg);
            });
        }
    }

    /** The client's team voice key turned team voice {@code team} (held down / toggled on, or released / toggled off). */
    public record Mode(boolean team) {
        void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(team);
        }

        static Mode decode(FriendlyByteBuf buf) {
            return new Mode(buf.readBoolean());
        }

        static void handle(Mode msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> TeamVoice.onClientMode(player, msg.team()));
        }
    }
}
