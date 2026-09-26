package net.camacraft.camafy.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.config.ModConfigEvent;

import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Moves stale defaults forward. Forge server configs live per world, and an old world keeps
 * whatever value a key had when it was first written, so a retuned default never reaches it.
 * Give the config an integer {@code configVersion} key; when a file from an older version
 * loads, any value STILL on its old default is moved to the new one. A value the player
 * changed never matches the old default, so it is never touched.
 * <pre>{@code
 * ConfigMigrator.register(modBus, SERVER_SPEC, SERVER.configVersion, 2, fromVersion -> {
 *     if (fromVersion < 2) ConfigMigrator.move(SERVER.biteChance, 0.10, 0.22);
 * });
 * }</pre>
 */
public final class ConfigMigrator {
    private ConfigMigrator() {}

    public static void register(IEventBus modBus, ForgeConfigSpec spec, ForgeConfigSpec.IntValue versionValue,
                                int currentVersion, IntConsumer migrateFrom) {
        modBus.addListener((ModConfigEvent.Loading event) -> {
            if (event.getConfig().getSpec() != spec) return;
            int version = versionValue.get();
            if (version >= currentVersion) return;
            migrateFrom.accept(version);
            versionValue.set(currentVersion);
        });
    }

    public static void move(ForgeConfigSpec.DoubleValue value, double oldDefault, double newDefault) {
        if (Math.abs(value.get() - oldDefault) < 1.0E-9) value.set(newDefault);
    }

    public static void move(ForgeConfigSpec.IntValue value, int oldDefault, int newDefault) {
        if (value.get() == oldDefault) value.set(newDefault);
    }

    public static <T> void move(ForgeConfigSpec.ConfigValue<T> value, T oldDefault, T newDefault) {
        if (Objects.equals(value.get(), oldDefault)) value.set(newDefault);
    }
}
