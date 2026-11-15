package net.camacraft.camafy.storage;

import javax.annotation.Nullable;

/**
 * The answer to one storage call (0.1.98). {@link #record()} is never null: the record after the change, the record
 * read, or, for a refusal ({@link Status#CONFLICT}, {@link Status#BELOW_FLOOR}), the record as it stands now, so the
 * caller can show or retry without another read; for a failure it is an absent record that names the namespace and key.
 * {@link #other()} is the second record of a {@link Storage#transfer} (the payee's), else null. {@link #message()} says
 * what went wrong in words staff can read; it is empty when all went well.
 *
 * @since 0.1.98
 */
public record StorageResult(Status status, StoredRecord record, String message, @Nullable StoredRecord other) {

    public enum Status {
        /** Done (a read: the record as it is, which may be absent). */
        OK,
        /** A put or delete named a version the record no longer has: nothing changed. {@code record} is the current one. */
        CONFLICT,
        /** An add or transfer would take the number below its floor: nothing changed. {@code record} is the current one. */
        BELOW_FLOOR,
        /**
         * Refused before anything was tried: an unknown or malformed namespace or key, a value too large, a field that is
         * not a number, a sum too large for a long.
         */
        REFUSED,
        /** The store can't be reached (the hub's link is down, the database is away, no server running): nothing done. */
        UNAVAILABLE,
        /** No answer in time from the hub: it may or may not have happened. Read again before deciding. */
        TIMED_OUT,
        /** The store failed (a file or the database could not be read or written): nothing is known to have changed. */
        FAILED,
        /** The storage layer is switched off ({@code [storage] enabled}). */
        DISABLED
    }

    public StorageResult {
        if (status == null) status = Status.FAILED;
        if (record == null) record = StoredRecord.absent("", "");
        if (message == null) message = "";
    }

    public boolean ok() {
        return status == Status.OK;
    }

    /** Done, and there is a record. */
    public boolean exists() {
        return status == Status.OK && record.exists();
    }

    /** Whether the store's answer is known (anything but unreachable, timed out, failed or off). */
    public boolean answered() {
        return status == Status.OK || status == Status.CONFLICT || status == Status.BELOW_FLOOR || status == Status.REFUSED;
    }

    public static StorageResult ok(StoredRecord record) {
        return new StorageResult(Status.OK, record, "", null);
    }

    public static StorageResult ok(StoredRecord record, @Nullable StoredRecord other) {
        return new StorageResult(Status.OK, record, "", other);
    }

    public static StorageResult conflict(StoredRecord current) {
        return new StorageResult(Status.CONFLICT, current, "the record changed since it was read (version " + current.version() + " now)", null);
    }

    public static StorageResult belowFloor(StoredRecord current, String message) {
        return new StorageResult(Status.BELOW_FLOOR, current, message, null);
    }

    public static StorageResult of(Status status, String namespace, String key, String message) {
        return new StorageResult(status, StoredRecord.absent(namespace, key), message, null);
    }

    @Override
    public String toString() {
        return status + (message.isEmpty() ? "" : " (" + message + ")") + " " + record;
    }
}
