package net.camacraft.camafy.screen;

import net.camacraft.camafy.Camafy;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The screens of {@code config/camafy/screens/}: one JSON file a screen, the file's name its id (an {@code id} in the
 * file is replaced by it). Read as a server starts and by {@code /screen reload}; a file that can't be read is
 * reported and left out, the others load.
 *
 * @since 0.1.95
 */
public final class ScreenFiles {
    private static volatile Map<String, ScreenDef> loaded = Map.of();

    private ScreenFiles() {}

    public static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve("camafy").resolve("screens");
    }

    /** Reads the folder again; returns a line for each file that could not be read. */
    public static synchronized List<String> reload() {
        Map<String, ScreenDef> next = new TreeMap<>();
        List<String> problems = new ArrayList<>();
        Path dir = folder();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            problems.add("the folder " + dir + " can't be made: " + e.getMessage());
        }
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : (Iterable<Path>) files.sorted()::iterator) {
                    String name = file.getFileName().toString();
                    if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".json") || !Files.isRegularFile(file)) continue;
                    String id = name.substring(0, name.length() - 5);
                    try {
                        if (Files.size(file) > ScreenDef.MAX_BYTES) throw new IOException("over " + ScreenDef.MAX_BYTES + " bytes");
                        com.google.gson.JsonElement json = com.google.gson.JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                        if (!json.isJsonObject()) throw new IOException("not a JSON object");
                        json.getAsJsonObject().addProperty("id", id);
                        next.put(id, ScreenDef.parse(json.getAsJsonObject()));
                    } catch (ScreenDef.Invalid e) {
                        problems.add(name + ": " + String.join("; ", e.problems()));
                    } catch (Exception e) {
                        problems.add(name + ": " + e.getMessage());
                    }
                }
            } catch (IOException e) {
                problems.add("the folder " + dir + " can't be read: " + e.getMessage());
            }
        }
        loaded = Collections.unmodifiableMap(next);
        for (String p : problems) Camafy.LOGGER.warn("[Camafy] config/camafy/screens: {}", p);
        if (!next.isEmpty()) Camafy.LOGGER.info("[Camafy] {} screen(s) read from config/camafy/screens", next.size());
        return problems;
    }

    @Nullable
    public static ScreenDef get(String id) {
        return loaded.get(id);
    }

    public static List<String> ids() {
        return new ArrayList<>(loaded.keySet());
    }
}
