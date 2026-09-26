package net.camacraft.camafy.data;

import net.camacraft.camafy.Camafy;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Per-player server state that cleans up after itself: an entry is dropped when its player
 * logs out, and everything is dropped when the server stops (so a second singleplayer world
 * in the same game session starts clean).
 * <pre>{@code
 * private static final PlayerSessions<Session> SESSIONS = PlayerSessions.create(id -> new Session());
 * Session s = SESSIONS.get(player);
 * }</pre>
 */
public final class PlayerSessions<T> {
    private static final List<PlayerSessions<?>> ALL = new CopyOnWriteArrayList<>();

    private final Map<UUID, T> sessions = new ConcurrentHashMap<>();
    private final Function<UUID, T> factory;
    private final boolean dropOnLogout;

    private PlayerSessions(Function<UUID, T> factory, boolean dropOnLogout) {
        this.factory = factory;
        this.dropOnLogout = dropOnLogout;
    }

    public static <T> PlayerSessions<T> create(Function<UUID, T> factory) {
        return register(new PlayerSessions<>(factory, true));
    }

    /** Sessions that survive a logout (still cleared when the server stops). */
    public static <T> PlayerSessions<T> createKeptOnLogout(Function<UUID, T> factory) {
        return register(new PlayerSessions<>(factory, false));
    }

    private static <T> PlayerSessions<T> register(PlayerSessions<T> sessions) {
        ALL.add(sessions);
        return sessions;
    }

    /** The player's session, created on first use. */
    public T get(Player player) {
        return sessions.computeIfAbsent(player.getUUID(), factory);
    }

    /** The player's session, or null if they have none. */
    public T peek(Player player) {
        return sessions.get(player.getUUID());
    }

    public T peek(UUID id) {
        return sessions.get(id);
    }

    public T remove(Player player) {
        return sessions.remove(player.getUUID());
    }

    public boolean has(Player player) {
        return sessions.containsKey(player.getUUID());
    }

    public Collection<T> values() {
        return sessions.values();
    }

    public Map<UUID, T> view() {
        return java.util.Collections.unmodifiableMap(sessions);
    }

    public void clear() {
        sessions.clear();
    }

    @Mod.EventBusSubscriber(modid = Camafy.MODID)
    public static final class Cleanup {
        private Cleanup() {}

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            UUID id = event.getEntity().getUUID();
            for (PlayerSessions<?> sessions : ALL) {
                if (sessions.dropOnLogout) sessions.sessions.remove(id);
            }
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            for (PlayerSessions<?> sessions : ALL) sessions.sessions.clear();
        }
    }
}
