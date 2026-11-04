package net.camacraft.camafy.bans;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.io.JsonStore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The ban list on disk: {@code config/camafy-itembans.json} in the instance (the whole state, hand-editable, the file
 * an admin copies to another server), its exports {@code config/camafy-itembans-<name>.json}, and a reader for
 * pitbox46's Item Banning file ({@code <save>/serverconfig/itemblacklist.json}: its item ids, nothing else).
 *
 * @since 0.1.70
 */
public final class BanFile {
    public static final String NAME = "camafy-itembans.json";
    private static final String EXPORT_PREFIX = "camafy-itembans-";

    private BanFile() {
    }

    /** The list's file in the instance's config folder. */
    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(NAME);
    }

    /** {@code config/camafy-itembans-<name>.json}; the name keeps letters, digits, dots, dashes and underscores. */
    public static Path exportPath(String name) {
        return FMLPaths.CONFIGDIR.get().resolve(EXPORT_PREFIX + safeName(name) + ".json");
    }

    public static String safeName(String name) {
        String s = name == null ? "" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        return s.isEmpty() ? "export" : s;
    }

    /** The names of the exports in the config folder. */
    public static List<String> exportNames() {
        List<String> out = new ArrayList<>();
        Path dir = FMLPaths.CONFIGDIR.get();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.list(dir)) {
            s.map(p -> p.getFileName().toString()).filter(n -> n.startsWith(EXPORT_PREFIX) && n.endsWith(".json")).sorted()
                    .forEach(n -> out.add(n.substring(EXPORT_PREFIX.length(), n.length() - ".json".length())));
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] item bans: couldn't list {}: {}", dir, e.toString());
        }
        return out;
    }

    public enum Status { OK, MISSING, BROKEN }

    /** What a read found: the list on OK, null with a reason on BROKEN, null on MISSING. */
    public record Read(@Nullable BanList list, Status status, String error) {
        public boolean ok() {
            return status == Status.OK;
        }
    }

    public static Read read(Path file) {
        if (!Files.exists(file)) return new Read(null, Status.MISSING, "");
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return new Read(BanList.fromJsonText(text), Status.OK, "");
        } catch (IOException | RuntimeException e) {
            String why = e.getMessage() == null ? e.toString() : e.getMessage();
            Camafy.LOGGER.error("[Camafy] item bans: couldn't read {}: {}", file, why);
            return new Read(null, Status.BROKEN, why);
        }
    }

    /** Writes atomically (a temporary file moved into place); false and a log line on failure. */
    public static boolean write(Path file, BanList list) {
        return JsonStore.standard().write(file, list.toJson());
    }

    public static @Nullable FileTime lastModified(Path file) {
        try {
            return Files.exists(file) ? Files.getLastModifiedTime(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The item ids in pitbox46's Item Banning file (its format differs between its builds, so every string anywhere in
     * it that names a registered item is taken; groups and predicates are left behind).
     */
    public static List<String> readItemBlacklist(Path file) {
        List<String> out = new ArrayList<>();
        if (!Files.exists(file)) return out;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            Set<String> ids = new LinkedHashSet<>();
            collectItemIds(root, ids);
            out.addAll(ids);
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] item bans: couldn't read {}: {}", file, e.toString());
        }
        return out;
    }

    private static void collectItemIds(JsonElement e, Set<String> out) {
        if (e == null || e.isJsonNull()) return;
        if (e.isJsonPrimitive()) {
            if (!e.getAsJsonPrimitive().isString()) return;
            String s = e.getAsString().trim();
            ResourceLocation id = ResourceLocation.tryParse(s);
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) out.add(id.toString());
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) collectItemIds(x, out);
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            for (String key : o.keySet()) collectItemIds(o.get(key), out);
        }
    }
}
