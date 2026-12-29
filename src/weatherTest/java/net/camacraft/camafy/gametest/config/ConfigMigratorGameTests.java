package net.camacraft.camafy.gametest.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.electronwill.nightconfig.toml.TomlParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigMigrator;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** {@link ConfigMigrator} on files of its own, with a thread that keeps reading them back as Forge does after a write. */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ConfigMigratorGameTests {
    private static final int ROUNDS = 40;
    private static final String OLD = """
            configVersion = 0

            [values]
            \tsize = 8.0
            \thints = true
            \tcount = 100
            \tplaces = ["kind:overworld"]
            \tlook = "OLD"

            [admin]
            \tsize = 7.5
            \tname = "mine"
            \tlast = 7
            """;

    private enum Look { OLD, NEW }

    private static final class Options {
        final ForgeConfigSpec spec;
        final ForgeConfigSpec.IntValue version, count, last;
        final ForgeConfigSpec.DoubleValue size, adminSize;
        final ForgeConfigSpec.BooleanValue hints;
        final ForgeConfigSpec.ConfigValue<List<? extends String>> places;
        final ForgeConfigSpec.EnumValue<Look> look;
        final ForgeConfigSpec.ConfigValue<String> name;

        Options() {
            ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
            version = builder.defineInRange("configVersion", 0, 0, 100);
            builder.push("values");
            size = builder.defineInRange("size", 3.0D, 0.0D, 10.0D);
            hints = builder.define("hints", false);
            count = builder.defineInRange("count", 50, 0, 1000);
            places = builder.defineList("places", List.of(), o -> o instanceof String);
            look = builder.defineEnum("look", Look.NEW);
            builder.pop().push("admin");
            adminSize = builder.defineInRange("size", 3.0D, 0.0D, 10.0D);
            name = builder.define("name", "standard");
            last = builder.defineInRange("last", 1, 0, 9);
            builder.pop();
            spec = builder.build();
        }

        void move(int from) {
            if (from >= 1) return;
            ConfigMigrator.move(size, 8.0D, 3.0D);
            ConfigMigrator.move(hints, true, false);
            ConfigMigrator.move(count, 100, 50);
            ConfigMigrator.move(places, List.of("kind:overworld"), List.of());
            ConfigMigrator.move(look, Look.OLD, Look.NEW);
            ConfigMigrator.move(adminSize, 8.0D, 3.0D);
        }
    }

    /** Every old default moves, and what was set by hand stays, in each of many rounds. */
    @GameTest(template = "weather_floor", batch = "camafy_config")
    public static void anOldFileMovesWhileItIsReadBack(GameTestHelper helper) throws Exception {
        Options options = new Options();
        Path folder = Files.createTempDirectory("camafy-config");
        Path path = folder.resolve("options.toml");
        Files.writeString(path, OLD);
        CommentedFileConfig loaded = CommentedFileConfig.builder(path).sync().preserveInsertionOrder().autosave().writingMode(WritingMode.REPLACE).build();
        loaded.load();
        options.spec.setConfig(loaded);
        AtomicBoolean over = new AtomicBoolean();
        Thread reader = new Thread(() -> {
            while (!over.get()) {
                loaded.load();
                options.spec.afterReload();
            }
        }, "config reader");
        reader.setDaemon(true);
        reader.start();
        Map<String, Integer> wrong = new TreeMap<>();
        try {
            for (int round = 0; round < ROUNDS; round++) {
                putBack(path, loaded);
                if (!ConfigMigrator.migrate(loaded, options.spec, options.version, 1, options::move)) wrong.merge("not moved", 1, Integer::sum);
                loaded.save();
                String values = values(path);
                if (!values.equals("1 3.0 false 50 [] NEW | 7.5 mine 7")) wrong.merge(values, 1, Integer::sum);
            }
        } finally {
            over.set(true);
            reader.join(2000);
            loaded.close();
            try (var files = Files.list(folder)) {
                for (Path file : files.toList()) Files.deleteIfExists(file);
            }
            Files.deleteIfExists(folder);
        }
        if (!wrong.isEmpty()) helper.fail("of " + ROUNDS + " rounds: " + wrong);
        else helper.succeed();
    }

    /** A file that is up to date is left alone, with a value on what was the default once. */
    @GameTest(template = "weather_floor", batch = "camafy_config")
    public static void aCurrentFileIsLeftAlone(GameTestHelper helper) throws Exception {
        Options options = new Options();
        Path path = Files.createTempFile("camafy-config", ".toml");
        Files.writeString(path, OLD.replace("configVersion = 0", "configVersion = 1"));
        CommentedFileConfig loaded = CommentedFileConfig.builder(path).sync().preserveInsertionOrder().autosave().writingMode(WritingMode.REPLACE).build();
        try {
            loaded.load();
            options.spec.setConfig(loaded);
            String current = Files.readString(path); // Forge has written its comments into it
            boolean moved = ConfigMigrator.migrate(loaded, options.spec, options.version, 1, options::move);
            if (moved || !Files.readString(path).equals(current) || options.count.get() != 100) helper.fail("a current file was changed: " + Files.readString(path));
            else helper.succeed();
        } finally {
            loaded.close();
            Files.deleteIfExists(path);
        }
    }

    /** Puts the old file in its place again and loads it. */
    private static void putBack(Path path, CommentedFileConfig loaded) throws IOException, InterruptedException {
        for (int attempt = 0; attempt < 200; attempt++) {
            Path next = path.resolveSibling("old.toml");
            Files.writeString(next, OLD);
            try {
                Files.move(next, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                loaded.load();
                return;
            } catch (IOException e) {
                // the reader has the file open
                Thread.sleep(1);
            }
        }
        throw new IOException("the old file couldn't be put back");
    }

    private static String values(Path path) {
        CommentedConfig file = new TomlParser().parse(path, FileNotFoundAction.THROW_ERROR);
        return file.get("configVersion") + " " + file.get("values.size") + " " + file.get("values.hints") + " " + file.get("values.count") + " "
                + file.get("values.places") + " " + file.get("values.look") + " | " + file.get("admin.size") + " " + file.get("admin.name") + " " + file.get("admin.last");
    }
}
