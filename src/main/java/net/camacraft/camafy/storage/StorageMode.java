package net.camacraft.camafy.storage;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Where the shared records are kept (0.1.98, {@code [storage] mode}).
 *
 * @since 0.1.98
 */
public enum StorageMode {
    /** {@link #NETWORK} on a member of a CamaCraft Networking network, {@link #LOCAL} everywhere else (the hub too). */
    AUTO,
    /** Files in a folder: the world's ({@code <world>/camafy/storage}) or {@code [storage] folder}. */
    LOCAL,
    /** Every call goes to the network's hub and is carried out there, on the hub's own mode. */
    NETWORK,
    /** A MySQL or MariaDB database ({@code [storage.database]}). */
    DATABASE;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    public static StorageMode parse(@Nullable String text) {
        if (text == null) return null;
        for (StorageMode m : values()) if (m.id().equals(text.trim().toLowerCase(Locale.ROOT))) return m;
        return null;
    }
}
