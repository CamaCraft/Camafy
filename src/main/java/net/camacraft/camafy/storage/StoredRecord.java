package net.camacraft.camafy.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import javax.annotation.Nullable;

/**
 * One record of the shared storage (0.1.98): a JSON object under a namespace and a key, with its version (1 for a new
 * record, one more for every change: what {@link Storage#put} compares) and when it last changed (epoch milliseconds).
 * A record that does not exist is a record too ({@link #exists()} false, version 0), so an answer always names what it
 * is about. Immutable: {@link #value()} hands out a copy.
 *
 * @since 0.1.98
 */
public final class StoredRecord {
    private final String namespace;
    private final String key;
    @Nullable
    private final JsonObject value;
    private final long version;
    private final long updated;

    private StoredRecord(String namespace, String key, @Nullable JsonObject value, long version, long updated) {
        this.namespace = namespace == null ? "" : namespace;
        this.key = key == null ? "" : key;
        this.value = value;
        this.version = value == null ? 0 : version;
        this.updated = value == null ? 0 : updated;
    }

    /** A record with this value (taken as it is: the caller hands it over). */
    public static StoredRecord of(String namespace, String key, JsonObject value, long version, long updated) {
        return new StoredRecord(namespace, key, value == null ? new JsonObject() : value, version, updated);
    }

    /** No record under this namespace and key. */
    public static StoredRecord absent(String namespace, String key) {
        return new StoredRecord(namespace, key, null, 0, 0);
    }

    public String namespace() {
        return namespace;
    }

    public String key() {
        return key;
    }

    public boolean exists() {
        return value != null;
    }

    /** The version: 0 when there is no record. */
    public long version() {
        return version;
    }

    /** When it last changed (epoch milliseconds), 0 when there is no record. */
    public long updated() {
        return updated;
    }

    /** A copy of the value: an empty object when there is no record. */
    public JsonObject value() {
        return value == null ? new JsonObject() : value.deepCopy();
    }

    /** The value without a copy, for this package (never handed to other mods). */
    @Nullable
    JsonObject raw() {
        return value;
    }

    public boolean has(String field) {
        return value != null && value.has(field);
    }

    /** A whole number in the value, or {@code fallback} when it is missing or not a number. */
    public long getLong(String field, long fallback) {
        JsonElement e = value == null ? null : value.get(field);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return fallback;
        try {
            return e.getAsLong();
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** A text in the value, or {@code fallback}. */
    public String getString(String field, String fallback) {
        JsonElement e = value == null ? null : value.get(field);
        if (e == null || !e.isJsonPrimitive()) return fallback;
        JsonPrimitive p = e.getAsJsonPrimitive();
        return p.isString() ? p.getAsString() : p.toString();
    }

    /** A true or false in the value, or {@code fallback}. */
    public boolean getBoolean(String field, boolean fallback) {
        JsonElement e = value == null ? null : value.get(field);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) return fallback;
        return e.getAsBoolean();
    }

    /** A copy of an object in the value, or null. */
    @Nullable
    public JsonObject getObject(String field) {
        JsonElement e = value == null ? null : value.get(field);
        return e != null && e.isJsonObject() ? e.getAsJsonObject().deepCopy() : null;
    }

    @Override
    public String toString() {
        return namespace + "/" + key + (value == null ? " (none)" : " v" + version + " " + value);
    }
}
