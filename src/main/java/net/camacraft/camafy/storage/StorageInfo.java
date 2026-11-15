package net.camacraft.camafy.storage;

import java.util.Map;
import java.util.TreeMap;

/**
 * What a backend says of itself (0.1.98): whether it answered, what it is ({@code backend}, for people: a folder, a
 * database without its password, the hub), every namespace it holds with its number of records, and how long the
 * question took.
 *
 * @since 0.1.98
 */
public record StorageInfo(StorageResult.Status status, String message, String backend, Map<String, Long> counts, long millis) {

    public StorageInfo {
        if (status == null) status = StorageResult.Status.FAILED;
        if (message == null) message = "";
        if (backend == null) backend = "";
        counts = counts == null ? Map.of() : java.util.Collections.unmodifiableMap(new TreeMap<>(counts));
    }

    public boolean ok() {
        return status == StorageResult.Status.OK;
    }

    public static StorageInfo failed(StorageResult.Status status, String backend, String message) {
        return new StorageInfo(status, message, backend, Map.of(), 0);
    }
}
