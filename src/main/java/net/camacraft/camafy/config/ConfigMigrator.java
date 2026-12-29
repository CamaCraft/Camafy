package net.camacraft.camafy.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.core.io.ParsingMode;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.electronwill.nightconfig.toml.TomlParser;
import com.mojang.logging.LogUtils;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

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
    private static final Logger LOGGER = LogUtils.getLogger();
    /** The file being brought up to date on this thread: {@link #move} works on it, not on the loaded values. */
    private static final ThreadLocal<CommentedConfig> FILE = new ThreadLocal<>();

    private ConfigMigrator() {}

    public static void register(IEventBus modBus, ForgeConfigSpec spec, ForgeConfigSpec.IntValue versionValue,
                                int currentVersion, IntConsumer migrateFrom) {
        modBus.addListener((ModConfigEvent.Loading event) -> {
            if (event.getConfig().getSpec() == spec && event.getConfig().getConfigData() instanceof CommentedFileConfig loaded) {
                migrate(loaded, spec, versionValue, currentVersion, migrateFrom);
            }
        });
    }

    /**
     * Brings one file up to date; {@link #register} calls it as the file loads.
     *
     * @return whether the file was from an older version and has its new values now
     */
    public static boolean migrate(CommentedFileConfig loaded, ForgeConfigSpec spec, ForgeConfigSpec.IntValue versionValue,
                                  int currentVersion, IntConsumer migrateFrom) {
        return edit(loaded, spec, file -> {
            int version = file.getIntOrElse(versionValue.getPath(), 0);
            if (version >= currentVersion) return false;
            FILE.set(file);
            try {
                migrateFrom.accept(version);
            } finally {
                FILE.remove();
            }
            file.set(versionValue.getPath(), currentVersion);
            return true;
        });
    }

    /**
     * Changes the file of a loaded config in one step and loads it again.
     *
     * <p>Forge reads a file back on a thread of its own a moment after every write. While it does, a loaded value reads
     * as its default and one that is set is lost. And after {@link ModConfigEvent.Loading} it writes the loaded values
     * back, over whatever was written to the file meanwhile. So the changes are made in a copy read from the file, which
     * takes the file's place and is then loaded.
     *
     * @param change gets the values as the file holds them and answers whether to keep what it changed
     * @return whether the file was changed
     */
    public static boolean edit(CommentedFileConfig loaded, ForgeConfigSpec spec, Predicate<CommentedConfig> change) {
        try {
            // the file itself, where the config folder holds a link to it
            Path path = loaded.getNioPath().toRealPath();
            CommentedConfig file = CommentedConfig.of(LinkedHashMap::new, TomlFormat.instance());
            new TomlParser().parse(path, file, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
            if (!change.test(file)) return false;
            replace(path, file);
            loaded.load();
            spec.afterReload();
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("{} couldn't be brought up to date and keeps its old values", loaded.getNioPath(), e);
            return false;
        }
    }

    public static void move(ForgeConfigSpec.DoubleValue value, double oldDefault, double newDefault) {
        ConfigMigrator.<Double>move((ForgeConfigSpec.ConfigValue<Double>) value, oldDefault, newDefault);
    }

    public static void move(ForgeConfigSpec.IntValue value, int oldDefault, int newDefault) {
        ConfigMigrator.<Integer>move((ForgeConfigSpec.ConfigValue<Integer>) value, oldDefault, newDefault);
    }

    public static <T> void move(ForgeConfigSpec.ConfigValue<T> value, T oldDefault, T newDefault) {
        CommentedConfig file = FILE.get();
        if (file == null) {
            if (same(value.get(), oldDefault)) value.set(newDefault);
        } else if (same(file.get(value.getPath()), oldDefault)) {
            file.set(value.getPath(), newDefault instanceof Enum<?> constant ? constant.name() : newDefault);
        }
    }

    /** Whether a value, as a file holds it or as its option gives it, is this default. */
    private static boolean same(Object value, Object expected) {
        if (value instanceof Number a && expected instanceof Number b) return Math.abs(a.doubleValue() - b.doubleValue()) < 1.0E-9;
        if (value instanceof String name && expected instanceof Enum<?> constant) return name.equalsIgnoreCase(constant.name());
        if (value instanceof List<?> a && expected instanceof List<?> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) if (!same(a.get(i), b.get(i))) return false;
            return true;
        }
        return Objects.equals(value, expected);
    }

    /** Puts these values in the file's place at once: whoever reads it finds either the old ones or the new ones. */
    private static void replace(Path path, CommentedConfig values) throws IOException {
        Path next = path.resolveSibling(path.getFileName() + ".new");
        try {
            TomlFormat.instance().createWriter().write(values, next, WritingMode.REPLACE);
            for (int attempt = 0; attempt < 20; attempt++) {
                try {
                    Files.move(next, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    return;
                } catch (IOException e) {
                    // Windows refuses while somebody has the file open
                    LockSupport.parkNanos(10_000_000L);
                }
            }
            // a file mounted into a container can't be replaced, only written
            Files.write(path, Files.readAllBytes(next));
        } finally {
            Files.deleteIfExists(next);
        }
    }
}
