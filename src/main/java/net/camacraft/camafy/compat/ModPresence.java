package net.camacraft.camafy.compat;

import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.LoadingModList;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Is a mod (or a class) present? Cached, and usable at any point in loading: it falls back to
 * FML's {@link LoadingModList} before {@link ModList} exists (mixin plugins, mod constructors).
 */
public final class ModPresence {
    private static final Map<String, Boolean> MODS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> CLASSES = new ConcurrentHashMap<>();

    private ModPresence() {}

    public static boolean isLoaded(String modId) {
        Boolean cached = MODS.get(modId);
        if (cached != null) return cached;
        ModList list = ModList.get();
        boolean loaded;
        if (list != null) {
            loaded = list.isLoaded(modId);
            MODS.put(modId, loaded); // ModList is final once built, so this is safe to cache
        } else {
            LoadingModList loading = LoadingModList.get();
            loaded = loading != null && loading.getModFileById(modId) != null;
        }
        return loaded;
    }

    /** True if any of the ids is loaded (forks of the same mod under different ids). */
    public static boolean anyLoaded(String... modIds) {
        for (String id : modIds) {
            if (isLoaded(id)) return true;
        }
        return false;
    }

    /**
     * Whether a class exists, checked by looking for its bytecode without loading or
     * initialising it. Catches renamed forks that keep the original package.
     */
    public static boolean hasClass(String className) {
        return CLASSES.computeIfAbsent(className, name -> {
            String path = name.replace('.', '/') + ".class";
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) loader = ModPresence.class.getClassLoader();
            return loader.getResource(path) != null;
        });
    }
}
