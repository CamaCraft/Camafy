package net.camacraft.camafy.protection;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * {@code camafy:protection} (0.1.129): what a protected player's game tells the server about being in control. Optional
 * on both sides and registered whatever the patches say (the client half acts only on what a server running
 * {@code login_protection} sends). Clientbound {@link Start} and {@link End} name the protection by a number; the
 * client's serverbound {@link Ready} (once a second while the world is drawn and no loading screen is up) and
 * {@link Input} (once, at the first movement, jump, sneak, attack or use key) carry that number back, so a report about
 * an earlier protection (sent from the dimension just left) never counts toward the next. The server takes both as a
 * client's word: they can only end a protection sooner, never keep one going.
 */
public final class ProtectionNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("protection"), "1");
    private static boolean registered;

    private ProtectionNet() {}

    /** Registers the messages once (from Camafy's mod constructor). */
    public static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Start.class, Start::encode, Start::decode, Start::handle);
        NET.clientbound(End.class, End::encode, End::decode, End::handle);
        NET.serverbound(Ready.class, Ready::encode, Ready::decode, Ready::handle);
        NET.serverbound(Input.class, Input::encode, Input::decode, Input::handle);
    }

    /** The player is protected until they are in control: report when the world is drawn, and the first input. */
    public record Start(int id) {
        static void encode(Start m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.id);
        }

        static Start decode(FriendlyByteBuf buf) {
            return new Start(buf.readVarInt());
        }

        static void handle(Start m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.protection.LoginProtectionClient.onStart(m.id));
        }
    }

    /** That protection is over: stop reporting. */
    public record End(int id) {
        static void encode(End m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.id);
        }

        static End decode(FriendlyByteBuf buf) {
            return new End(buf.readVarInt());
        }

        static void handle(End m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.protection.LoginProtectionClient.onEnd(m.id));
        }
    }

    /** The world is drawn and no loading screen is up (sent once a second while that holds). */
    public record Ready(int id) {
        static void encode(Ready m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.id);
        }

        static Ready decode(FriendlyByteBuf buf) {
            return new Ready(buf.readVarInt());
        }

        static void handle(Ready m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, p -> LoginProtection.onReady(p, m.id));
        }
    }

    /** The player pressed a movement, jump, sneak, attack or use key with every loading screen gone. */
    public record Input(int id) {
        static void encode(Input m, FriendlyByteBuf buf) {
            buf.writeVarInt(m.id);
        }

        static Input decode(FriendlyByteBuf buf) {
            return new Input(buf.readVarInt());
        }

        static void handle(Input m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, p -> LoginProtection.onInput(p, m.id));
        }
    }
}
