package net.camacraft.camafy.storage;

import java.util.List;

/**
 * The keys of one namespace (0.1.98), in order. {@link Storage#list} gathers every page; a backend answers a page at a
 * time ({@code more}: there are keys after the last one).
 *
 * @since 0.1.98
 */
public record StorageKeys(StorageResult.Status status, List<String> keys, boolean more, String message) {

    public StorageKeys {
        if (status == null) status = StorageResult.Status.FAILED;
        keys = keys == null ? List.of() : List.copyOf(keys);
        if (message == null) message = "";
    }

    public boolean ok() {
        return status == StorageResult.Status.OK;
    }

    public static StorageKeys ok(List<String> keys, boolean more) {
        return new StorageKeys(StorageResult.Status.OK, keys, more, "");
    }

    public static StorageKeys failed(StorageResult.Status status, String message) {
        return new StorageKeys(status, List.of(), false, message);
    }
}
