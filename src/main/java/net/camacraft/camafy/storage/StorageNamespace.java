package net.camacraft.camafy.storage;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;

/**
 * A registered namespace (0.1.98), what {@link Storage#namespace} hands its mod: the same calls as {@link Storage}
 * without naming the namespace each time, and with a player's UUID as the key where that is the record's subject.
 *
 * <pre>{@code
 * static final StorageNamespace STATS = Storage.namespace("gamestart.stats");
 * STATS.add(player.getUUID(), "wins", 1, Storage.NO_FLOOR);
 * }</pre>
 *
 * @since 0.1.98
 */
public final class StorageNamespace {
    private final String name;

    StorageNamespace(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    public CompletableFuture<StorageResult> get(String key) {
        return Storage.get(name, key);
    }

    public CompletableFuture<StorageResult> get(UUID key) {
        return Storage.get(name, String.valueOf(key));
    }

    public CompletableFuture<StorageResult> put(String key, JsonObject value, long expectedVersion) {
        return Storage.put(name, key, value, expectedVersion);
    }

    public CompletableFuture<StorageResult> put(UUID key, JsonObject value, long expectedVersion) {
        return Storage.put(name, String.valueOf(key), value, expectedVersion);
    }

    public CompletableFuture<StorageResult> update(String key, UnaryOperator<JsonObject> change) {
        return Storage.update(name, key, change);
    }

    public CompletableFuture<StorageResult> update(UUID key, UnaryOperator<JsonObject> change) {
        return Storage.update(name, String.valueOf(key), change);
    }

    public CompletableFuture<StorageResult> delete(String key, long expectedVersion) {
        return Storage.delete(name, key, expectedVersion);
    }

    public CompletableFuture<StorageResult> delete(UUID key, long expectedVersion) {
        return Storage.delete(name, String.valueOf(key), expectedVersion);
    }

    public CompletableFuture<StorageResult> add(String key, String field, long delta, long floor) {
        return Storage.add(name, key, field, delta, floor, null);
    }

    public CompletableFuture<StorageResult> add(UUID key, String field, long delta, long floor) {
        return Storage.add(name, String.valueOf(key), field, delta, floor, null);
    }

    public CompletableFuture<StorageResult> add(String key, String field, long delta, long floor, @Nullable JsonObject alsoSet) {
        return Storage.add(name, key, field, delta, floor, alsoSet);
    }

    public CompletableFuture<StorageResult> transfer(String fromKey, String toKey, String field, long amount, long floor) {
        return Storage.transfer(name, fromKey, toKey, field, amount, floor, null, null);
    }

    public CompletableFuture<StorageKeys> list() {
        return Storage.list(name);
    }

    public Optional<StoredRecord> cached(String key) {
        return Storage.cached(name, key);
    }

    public Optional<StoredRecord> cached(UUID key) {
        return Storage.cached(name, String.valueOf(key));
    }

    public void listen(StorageListener listener) {
        Storage.listen(name, listener);
    }

    @Override
    public String toString() {
        return name;
    }
}
