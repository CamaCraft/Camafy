package net.camacraft.camafy.client.input;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registered {@link KeyResolver}s, asked in registration order. A resolver that throws is
 * logged once and dropped, so a broken integration degrades to "Not Bound" instead of erroring
 * every frame. {@link Keys} is the usual way in.
 */
public final class KeyResolvers {
    private record Entry(ResourceLocation id, KeyResolver resolver) {}

    private static final List<Entry> RESOLVERS = new CopyOnWriteArrayList<>();

    private KeyResolvers() {}

    /** Adds a resolver, replacing any earlier one with this id. Safe from mod setup. */
    public static void register(ResourceLocation id, KeyResolver resolver) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(resolver, "resolver");
        RESOLVERS.removeIf(e -> e.id.equals(id));
        RESOLVERS.add(new Entry(id, resolver));
    }

    public static void unregister(ResourceLocation id) {
        RESOLVERS.removeIf(e -> e.id.equals(id));
    }

    public static boolean isEmpty() {
        return RESOLVERS.isEmpty();
    }

    /** The first resolver's route for an unbound mapping, or null if none manages it. */
    @Nullable
    public static KeyRoute resolve(KeyMapping mapping) {
        for (Entry entry : RESOLVERS) {
            try {
                KeyRoute route = entry.resolver.resolve(mapping);
                if (route != null) return route;
            } catch (RuntimeException | LinkageError e) {
                drop(entry, e);
            }
        }
        return null;
    }

    /** Whether any resolver is holding {@code mapping} down itself. */
    public static boolean holdsDown(KeyMapping mapping) {
        for (Entry entry : RESOLVERS) {
            try {
                if (entry.resolver.holdsDown(mapping)) return true;
            } catch (RuntimeException | LinkageError e) {
                drop(entry, e);
            }
        }
        return false;
    }

    private static void drop(Entry entry, Throwable t) {
        RESOLVERS.remove(entry);
        LogOnce.error(Camafy.LOGGER, "camafy:key_resolver/" + entry.id,
                "Key resolver '{}' threw and has been removed for this session", entry.id, t);
    }
}
