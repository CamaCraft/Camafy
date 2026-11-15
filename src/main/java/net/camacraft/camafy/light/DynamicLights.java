package net.camacraft.camafy.light;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The pack's dynamic lights, shared between the mods (0.1.84). A mod that wants something to shine (a kart's headlights, an
 * NPC's torch, a glowing liquid on a body, a meteor's trail) registers a {@link DynamicLightProvider}; Lively Lighting takes
 * the lights and draws them on the client or places light blocks for them on the server, with the shapes and colours it
 * draws its own. A mod that wants to know how much dynamic light reaches a place (a mob that fears light, a plant under a
 * carried lamp) asks {@link #lightAt}; Lively Lighting answers it on both sides, 0 when it isn't installed. Camafy itself
 * draws nothing: without Lively Lighting the providers are never asked.
 */
public final class DynamicLights {
    /** Who answers {@link #lightAt}: the dynamic lighting mod, if present. */
    public interface Query {
        /** The dynamic light level (0 to 15) reaching a world position. */
        float levelAt(Level level, Vec3 pos);
    }

    private static final CopyOnWriteArrayList<DynamicLightProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    /** The providers whose failure has been logged: each is named once (0.1.88), not on every tick it fails. */
    private static final java.util.Set<Class<?>> FAILED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile @Nullable Query query;

    private DynamicLights() {}

    /** Registers a provider (once; a second registration of the same object is ignored). Both sides. */
    public static void register(DynamicLightProvider provider) {
        if (provider != null && !PROVIDERS.contains(provider)) PROVIDERS.add(provider);
    }

    public static void unregister(DynamicLightProvider provider) {
        PROVIDERS.remove(provider);
    }

    public static List<DynamicLightProvider> providers() {
        return PROVIDERS;
    }

    public static boolean hasProviders() {
        return !PROVIDERS.isEmpty();
    }

    /**
     * Every provider's lights for a level at a moment; a provider that throws is skipped, and its exception logged the first
     * time. A provider that failed on every tick (one naming a client class on a dedicated server) wrote ten thousand lines
     * to the server's log in half a minute before 0.1.88.
     */
    public static void collect(Level level, float partialTick, Consumer<LightSource> out) {
        for (DynamicLightProvider p : PROVIDERS) {
            try {
                p.collect(level, partialTick, out);
            } catch (RuntimeException | LinkageError e) {
                if (FAILED.add(p.getClass())) {
                    net.camacraft.camafy.Camafy.LOGGER.warn("[Camafy] the dynamic light provider {} failed; its lights are skipped (said once)", p.getClass().getName(), e);
                }
            }
        }
    }

    /** The dynamic lighting mod sets who answers {@link #lightAt}. */
    public static void setQuery(@Nullable Query q) {
        query = q;
    }

    /** The dynamic light (0 to 15) reaching a world position from carried, worn and moving lights; 0 without a dynamic lighting mod. */
    public static float lightAt(Level level, Vec3 pos) {
        Query q = query;
        return q == null ? 0f : q.levelAt(level, pos);
    }
}
