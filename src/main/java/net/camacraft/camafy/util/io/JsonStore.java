package net.camacraft.camafy.util.io;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.camacraft.camafy.Camafy;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * JSON files on disk, done safely: always UTF-8, written to a temporary file and moved into
 * place so a crash mid-write can't leave half a file, and a file that fails to parse is
 * backed up (never silently overwritten) so a player's hand edits aren't lost.
 */
public final class JsonStore {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Gson gson;

    public JsonStore(Gson gson) {
        this.gson = gson;
    }

    /** A store using {@link #GSON}. */
    public static JsonStore standard() {
        return new JsonStore(GSON);
    }

    public Gson gson() {
        return gson;
    }

    /** Reads {@code file}; {@link Result#missing()} if it doesn't exist, {@link Result#broken()} if it doesn't parse. */
    public <T> Result<T> read(Path file, Type type) {
        if (!Files.exists(file)) return new Result<>(null, Status.MISSING);
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            T value = gson.fromJson(text, type);
            return value == null ? new Result<>(null, Status.BROKEN) : new Result<>(value, Status.OK);
        } catch (IOException | JsonParseException | IllegalStateException e) {
            Camafy.LOGGER.error("Failed to read {}: {}", file, e.toString());
            return new Result<>(null, Status.BROKEN);
        }
    }

    /**
     * Reads {@code file}, or returns {@code defaults} (and writes them) when it is missing.
     * A broken file is copied to {@code <name>.broken} and left in place, then defaults are used.
     */
    public <T> T readOrCreate(Path file, Type type, T defaults) {
        Result<T> result = read(file, type);
        switch (result.status()) {
            case OK -> { return result.value(); }
            case MISSING -> {
                write(file, defaults);
                return defaults;
            }
            default -> {
                backupBroken(file);
                return defaults;
            }
        }
    }

    /** Writes atomically; returns false (and logs) on failure. */
    public boolean write(Path file, Object value) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, gson.toJson(value), StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            Camafy.LOGGER.error("Failed to write {}: {}", file, e.toString());
            return false;
        }
    }

    /** Copies an unreadable file aside as {@code <name>.broken} so it can be fixed by hand. */
    public static void backupBroken(Path file) {
        try {
            Path backup = file.resolveSibling(file.getFileName() + ".broken");
            Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            Camafy.LOGGER.warn("{} could not be read; kept a copy at {}", file, backup);
        } catch (IOException e) {
            Camafy.LOGGER.error("Failed to back up {}: {}", file, e.toString());
        }
    }

    /** Every {@code .json} file directly inside {@code dir}. */
    public static List<Path> listJson(Path dir) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().forEach(out::add);
        } catch (IOException e) {
            Camafy.LOGGER.error("Failed to list {}: {}", dir, e.toString());
        }
        return out;
    }

    public enum Status { OK, MISSING, BROKEN }

    public record Result<T>(T value, Status status) {
        public boolean ok() { return status == Status.OK; }
        public boolean missing() { return status == Status.MISSING; }
        public boolean broken() { return status == Status.BROKEN; }
    }
}
