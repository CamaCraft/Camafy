package net.camacraft.camafy.social;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A player's shown name (0.1.134; library code, inert until a mod sets one): the name a mod gives a player in place of
 * their account name (CamaCraft Social's {@code /nick}). {@link #set} makes it the player's display name on the server
 * (Forge's {@code PlayerEvent.NameFormat}: chat lines, death and join messages, command feedback) and sends it to
 * every client with Camafy over {@code camafy:names} (clientbound, optional), where the same event gives it to the
 * name tag above the player's head. The tab list's entry is the setting mod's own ({@code TabListNameFormat}).
 * Commands still take account names. Nothing is saved here: the mod that sets a name keeps it and sets it again at
 * each login. Server thread.
 */
public final class DisplayNames {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("names"), "1");
    private static final int MAX_JSON = 4096;

    /** What the server shows (server side) and what the server sent (client side). */
    private static final Map<UUID, Component> SERVER = new ConcurrentHashMap<>();
    private static final Map<UUID, Component> CLIENT = new ConcurrentHashMap<>();
    private static boolean registered;

    private DisplayNames() {}

    /** Called once from Camafy's constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(Name.class, Name::encode, Name::decode, Name::handle);
        forge.addListener(EventPriority.LOW, DisplayNames::onNameFormat);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || SERVER.isEmpty() || !NET.hasChannel(p)) return;
            SERVER.forEach((id, name) -> NET.toPlayer(p, new Name(id, name)));
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && SERVER.remove(p.getUUID()) != null) broadcast(p.getServer(), new Name(p.getUUID(), null));
        });
        forge.addListener((ServerStoppedEvent e) -> SERVER.clear());
    }

    /** Gives {@code player} the shown name {@code name}, or with null their account name back. */
    public static void set(ServerPlayer player, @Nullable Component name) {
        UUID id = player.getUUID();
        Component before = name == null ? SERVER.remove(id) : SERVER.put(id, name.copy());
        if (name == null ? before == null : name.equals(before)) return;
        player.refreshDisplayName();
        broadcast(player.getServer(), new Name(id, name));
    }

    /** The shown name a mod gave the player, or null. */
    @Nullable
    public static Component get(UUID player) {
        return player == null ? null : SERVER.get(player);
    }

    private static void broadcast(@Nullable MinecraftServer server, Name message) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (NET.hasChannel(p)) NET.toPlayer(p, message);
    }

    private static void onNameFormat(PlayerEvent.NameFormat event) {
        if (event.getEntity() == null) return;
        boolean client = event.getEntity().level().isClientSide();
        Component name = (client ? CLIENT : SERVER).get(event.getEntity().getUUID());
        if (name != null) event.setDisplayname(name.copy());
    }

    /** Client side: what the server sent for {@code player}, or null. */
    @Nullable
    public static Component shownOnClient(UUID player) {
        return CLIENT.get(player);
    }

    /** Client side: the connection ended. */
    public static void clearClient() {
        CLIENT.clear();
    }

    /** A player's shown name, or none ({@code name} null). */
    public record Name(UUID player, @Nullable Component name) {
        static void encode(Name m, FriendlyByteBuf buf) {
            buf.writeUUID(m.player);
            String json = m.name == null ? "" : Component.Serializer.toJson(m.name);
            buf.writeUtf(json.length() > MAX_JSON ? "" : json, MAX_JSON);
        }

        static Name decode(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            String json = buf.readUtf(MAX_JSON);
            Component name = null;
            if (!json.isEmpty()) {
                try {
                    name = Component.Serializer.fromJson(json);
                } catch (RuntimeException e) {
                    name = null;
                }
            }
            return new Name(id, name);
        }

        static void handle(Name m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> {
                if (m.name == null) CLIENT.remove(m.player);
                else CLIENT.put(m.player, m.name);
                net.camacraft.camafy.client.social.DisplayNamesClient.refresh(m.player);
            });
        }
    }
}
