package net.camacraft.camafy.storage;

/**
 * A record changed (0.1.98), as {@link Storage#listen} tells it: the record as it is now ({@link StoredRecord#exists()}
 * false when it was deleted), the server whose change it was ({@code server}: its id in the network, "" outside one) and
 * whether that is this server ({@code here}).
 *
 * @since 0.1.98
 */
public record StorageChange(String namespace, String key, StoredRecord record, String server, boolean here) {

    public boolean deleted() {
        return !record.exists();
    }
}
