package net.camacraft.camafy.compat.vs.impl;

import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.valkyrienskies.core.api.event.RegisteredListener;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The listeners Valkyrien Skies 2.4.11 registers on the client for every world and never takes back, kept so the world
 * can be let go when the client leaves it (patch {@code client_worlds_released}, 0.1.121). VS's
 * {@code EntitySectionStorage.setLevel} hangs a ship-load listener on its static {@code ShipLoadEventClient} for every
 * client world's entity storage ({@code mixin.vs.EntitySectionStorageShipLoadMixin} keeps its handle here, by world),
 * and each {@code SeamlessChunksManager} (one per connection) registers two packet handlers and another ship-load
 * listener ({@code mixin.vs.SeamlessChunksManagerListenersMixin} takes those back when VS cleans the manager up). Every
 * world the client left stayed reachable through them, with its player, its connection and its entities.
 */
public final class ClientShipListeners {
    private static final Map<Level, List<RegisteredListener>> BY_LEVEL = new IdentityHashMap<>();
    private static int released;

    private ClientShipListeners() {}

    /** A listener VS registered for this client world (any thread). */
    public static void kept(Level level, @Nullable RegisteredListener listener) {
        if (listener == null || level == null) return;
        synchronized (BY_LEVEL) {
            BY_LEVEL.computeIfAbsent(level, l -> new ArrayList<>()).add(listener);
        }
    }

    /** The world is left: its listeners are taken back. */
    public static void release(Level level) {
        List<RegisteredListener> list;
        synchronized (BY_LEVEL) {
            list = BY_LEVEL.remove(level);
        }
        unregister(list);
    }

    /** Every world but this one is left (a login: whatever an unload missed). */
    public static void releaseAllBut(@Nullable Level current) {
        List<RegisteredListener> all = new ArrayList<>();
        synchronized (BY_LEVEL) {
            for (Iterator<Map.Entry<Level, List<RegisteredListener>>> it = BY_LEVEL.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Level, List<RegisteredListener>> e = it.next();
                if (e.getKey() == current) continue;
                all.addAll(e.getValue());
                it.remove();
            }
        }
        unregister(all);
    }

    /** Takes back listeners a VS object kept itself (the seamless chunks manager's). */
    public static void unregister(@Nullable List<RegisteredListener> list) {
        if (list == null) return;
        for (RegisteredListener l : list) {
            try {
                l.unregister();
                released++;
            } catch (RuntimeException e) {
                // already gone
            }
        }
    }

    /** How many worlds still have listeners kept here, and how many listeners were taken back (the harness reads them). */
    public static int worldsHeld() {
        synchronized (BY_LEVEL) {
            return BY_LEVEL.size();
        }
    }

    public static int released() {
        return released;
    }
}
