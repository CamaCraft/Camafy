package net.camacraft.camafy.skin;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@code camafy:skin}: the skins {@link PlayerSkins} gives players, from the server to the clients. Clientbound only
 * and optional on both sides. One message, {@link Show}: the entry's {@code textures} value and signature from now on
 * (their own again when {@code own} is set; an empty value then means "ask Mojang as the game does").
 *
 * @since 0.1.134
 */
public final class SkinNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("skin"), "1");
    static final int MAX_VALUE = 16384;
    static final int MAX_SIGNATURE = 2048;
    private static boolean registered;

    private SkinNet() {}

    static synchronized void init() {
        if (registered) return;
        registered = true;
        NET.clientbound(Show.class, Show::encode, Show::decode, Show::handle);
    }

    public record Show(UUID player, String value, String signature, boolean own) {
        static void encode(Show m, FriendlyByteBuf buf) {
            buf.writeUUID(m.player);
            boolean fits = m.value.length() <= MAX_VALUE && m.signature.length() <= MAX_SIGNATURE;
            buf.writeUtf(fits ? m.value : "", MAX_VALUE);
            buf.writeUtf(fits ? m.signature : "", MAX_SIGNATURE);
            buf.writeBoolean(m.own);
        }

        static Show decode(FriendlyByteBuf buf) {
            return new Show(buf.readUUID(), buf.readUtf(MAX_VALUE), buf.readUtf(MAX_SIGNATURE), buf.readBoolean());
        }

        static void handle(Show m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.skin.PlayerSkinsClient.onShow(m.player, m.value, m.signature, m.own));
        }
    }
}
