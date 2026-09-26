package net.camacraft.camafy.minigame;

import net.camacraft.camafy.Camafy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The registry of hostable minigames. Providers register while mods load; hosts read it when a
 * server starts, by which point every mod has finished loading, so neither side needs a load
 * order relative to the other.
 * <pre>{@code
 * // MKW's common setup:
 * Minigames.register(RaceMinigameProvider.INSTANCE);
 * // Game Start, on server start:
 * for (MinigameProvider p : Minigames.all()) host(p);
 * }</pre>
 *
 * <p>Safe from any thread: FML constructs mods and runs their common setup in parallel, so two
 * providers can register at the same moment.
 */
public final class Minigames {
    /** Hosts use the id as a game type, objective and command argument, so it stays plain. */
    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");
    private static final Map<String, MinigameProvider> PROVIDERS = new LinkedHashMap<>();

    private Minigames() {}

    /**
     * Registers a provider, from a mod constructor or common setup. Hosts read the registry when
     * a server starts, so a provider registered later only reaches them on the next start.
     * Registering the same instance twice is a no-op.
     *
     * @throws IllegalArgumentException if the id isn't lowercase {@code [a-z0-9_]}
     * @throws IllegalStateException    if a different provider already has the id
     */
    public static void register(MinigameProvider provider) {
        Objects.requireNonNull(provider, "provider");
        String id = provider.id();
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Minigame id must be lowercase [a-z0-9_]: '" + id + "' from " + provider.getClass().getName());
        }
        synchronized (PROVIDERS) {
            MinigameProvider existing = PROVIDERS.putIfAbsent(id, provider);
            if (existing == provider) return;
            if (existing != null) {
                throw new IllegalStateException("Minigame id '" + id + "' is taken by " + existing.getClass().getName()
                        + "; " + provider.getClass().getName() + " needs another");
            }
        }
        Camafy.LOGGER.info("Minigame '{}' ({}) registered", id, provider.displayName());
    }

    /**
     * The provider with this id, or null. Case-insensitive, because hosts keep ids that staff
     * typed or hand-edited into a config file.
     */
    public static MinigameProvider get(String id) {
        if (id == null) return null;
        synchronized (PROVIDERS) {
            return PROVIDERS.get(id.toLowerCase(Locale.ROOT));
        }
    }

    /** Every provider in registration order. A snapshot, so it is safe to iterate at any time. */
    public static List<MinigameProvider> all() {
        synchronized (PROVIDERS) {
            return List.copyOf(PROVIDERS.values());
        }
    }
}
