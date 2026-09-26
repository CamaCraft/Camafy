package net.camacraft.camafy.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Reading config values safely. {@code ConfigValue.get()} throws until its file has loaded, and
 * a SERVER config isn't loaded at all on a client that hasn't joined a world yet.
 */
public final class ConfigUtil {
    private ConfigUtil() {}

    /** The value, or its declared default if the file hasn't loaded yet. */
    public static <T> T getOr(ForgeConfigSpec.ConfigValue<T> value) {
        try {
            return value.get();
        } catch (IllegalStateException | NullPointerException e) {
            return value.getDefault();
        }
    }

    /** The value, or {@code fallback} if the file hasn't loaded yet. */
    public static <T> T getOr(ForgeConfigSpec.ConfigValue<T> value, T fallback) {
        try {
            return value.get();
        } catch (IllegalStateException | NullPointerException e) {
            return fallback;
        }
    }

    public static boolean isLoaded(ForgeConfigSpec spec) {
        return spec.isLoaded();
    }
}
