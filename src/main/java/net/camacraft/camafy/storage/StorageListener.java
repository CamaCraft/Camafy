package net.camacraft.camafy.storage;

/**
 * Hears changes of records in one namespace (0.1.98), on the server thread: changes made here and, in a network,
 * changes made on other servers (the hub tells every server). See {@link Storage#listen}.
 *
 * @since 0.1.98
 */
@FunctionalInterface
public interface StorageListener {
    void changed(StorageChange change);
}
