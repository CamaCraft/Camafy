package net.camacraft.camafy.minigame;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Mechanics the client decides, refused by the server through {@link MatchPolicies#mayUse}. Combat Roll's roll and Go
 * Prone's prone are made by the player's own client and the server only hears of them afterwards, so a refusal must
 * reach the client: the server looks at each online player's refusals of the mechanics registered here twice a second
 * and tells a client whose set changed ({@code camafy:mechanics}, clientbound, optional on both sides), and Camafy's
 * hooks into those mods ask {@link #refusedHere} on the client and {@code MatchPolicies.mayUse} on the server. A client
 * without the channel is told nothing; the server's own refusal still holds for it (a roll gives no invulnerability, a
 * prone is not taken).
 *
 * <p>Nothing is looked at while no host is registered and nobody is refused.
 *
 * @since 0.1.95
 */
public final class MechanicGates {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("mechanics"), "1");
    private static final int LOOK_TICKS = 10;

    private static final Set<ResourceLocation> GATED = new java.util.concurrent.CopyOnWriteArraySet<>();
    /** What each player's client was last told is refused (server thread). */
    private static final Map<UUID, Set<String>> TOLD = new HashMap<>();
    /** What the server refuses the local player (client side). */
    private static volatile Set<String> refusedHere = Set.of();
    private static final List<Consumer<Set<String>>> CLIENT_LISTENERS = new CopyOnWriteArrayList<>();
    private static boolean registered;

    private MechanicGates() {}

    /** Called once from Camafy's mod constructor, on either side. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(Refused.class, Refused::encode, Refused::decode, Refused::handle);
        forge.addListener(MechanicGates::onServerTick);
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> TOLD.remove(e.getEntity().getUUID()));
    }

    /** A mechanic its mod makes on the client: its refusals are sent to each player's client. Any thread, at setup. */
    public static void clientDecides(ResourceLocation mechanic) {
        GATED.add(mechanic);
    }

    /** Client side: whether the server refuses the local player this mechanic (false on a server that never said). */
    public static boolean refusedHere(ResourceLocation mechanic) {
        Set<String> refused = refusedHere;
        return !refused.isEmpty() && refused.contains(mechanic.toString());
    }

    /** Client side: told on the client thread whenever the set of refused mechanics changes (to stand a player up). */
    public static void onClientChange(Consumer<Set<String>> listener) {
        CLIENT_LISTENERS.add(listener);
    }

    /** The client left the server: nothing is refused any more. Client thread. */
    public static void clientReset() {
        apply(List.of());
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || GATED.isEmpty()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % LOOK_TICKS != 0) return;
        if (TOLD.isEmpty() && !MatchPolicies.any()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Set<String> refused = new TreeSet<>();
            for (ResourceLocation mechanic : GATED) {
                if (!MatchPolicies.mayUse(player, mechanic)) refused.add(mechanic.toString());
            }
            Set<String> told = TOLD.getOrDefault(player.getUUID(), Set.of());
            if (refused.equals(told)) continue;
            if (refused.isEmpty()) TOLD.remove(player.getUUID());
            else TOLD.put(player.getUUID(), refused);
            if (NET.hasChannel(player)) NET.toPlayer(player, new Refused(new ArrayList<>(refused)));
        }
    }

    private static void apply(List<String> refused) {
        Set<String> now = refused.isEmpty() ? Set.of() : Set.copyOf(refused);
        if (now.equals(refusedHere)) return;
        refusedHere = now;
        for (Consumer<Set<String>> listener : CLIENT_LISTENERS) {
            try {
                listener.accept(now);
            } catch (RuntimeException | LinkageError e) {
                Camafy.LOGGER.error("[Camafy] a listener of refused mechanics failed", e);
            }
        }
    }

    /** The mechanics the server refuses this client's player now: the whole set, replacing the last. */
    public record Refused(List<String> mechanics) {
        private static final int MAX = 64;

        static void encode(Refused m, FriendlyByteBuf buf) {
            int n = Math.min(MAX, m.mechanics.size());
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) buf.writeUtf(m.mechanics.get(i), 128);
        }

        static Refused decode(FriendlyByteBuf buf) {
            int n = Math.min(MAX, buf.readVarInt());
            List<String> out = new ArrayList<>(n);
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < n; i++) {
                String id = buf.readUtf(128);
                if (seen.add(id)) out.add(id);
            }
            return new Refused(out);
        }

        static void handle(Refused m, java.util.function.Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> apply(m.mechanics));
        }
    }
}
