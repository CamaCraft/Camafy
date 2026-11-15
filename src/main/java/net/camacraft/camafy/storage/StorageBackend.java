package net.camacraft.camafy.storage;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.concurrent.CompletableFuture;

/**
 * Where records are kept (0.1.98): a folder ({@link LocalBackend}), a database ({@link DatabaseBackend}) or the
 * network's hub ({@link NetworkBackend}). Mods never talk to a backend: they ask {@link Storage}, which checks names,
 * sizes and namespaces first, picks the backend of the mode in use, keeps the cache and tells listeners and other
 * servers. Tools and tests may make one ({@code /camafy storage migrate} copies from one to another).
 *
 * <p>Every call is asynchronous and its future always completes normally (an error is a result with its status, never
 * an exception). Names reach a backend already checked and lower-cased. Versions: a record that does not exist is
 * version 0, a new one version 1, each change one more. {@code expected} is {@link Storage#ANY_VERSION} (no check),
 * 0 (only while there is no record) or the version the record must have.
 *
 * @since 0.1.98
 */
public interface StorageBackend {

    /** {@code local}, {@code database} or {@code network}. */
    String kind();

    /** What it is, for people (a folder, a database's address without its password, the hub). */
    String describe();

    /** Whether several servers may be using the same records directly (a database, a folder named in the config). */
    boolean shared();

    CompletableFuture<StorageResult> get(String namespace, String key);

    /**
     * Writes {@code value} when the record's version is {@code expected} (or always, for {@link Storage#ANY_VERSION}).
     * {@code version} and {@code updated} are for a migration: 0 means the next version and now; a version given is
     * used only when it is above the record's present one.
     */
    CompletableFuture<StorageResult> put(String namespace, String key, JsonObject value, long expected, long version, long updated);

    /** Deletes the record when its version is {@code expected} (or always). Deleting nothing is OK. */
    CompletableFuture<StorageResult> delete(String namespace, String key, long expected);

    /** Up to {@code limit} keys after {@code after} ("" for the first page), in order. */
    CompletableFuture<StorageKeys> list(String namespace, String after, int limit);

    /**
     * Adds {@code delta} to the whole number {@code field} (a missing record or field counts as 0) in one step, refused
     * ({@link StorageResult.Status#BELOW_FLOOR}) when the result would be below {@code floor}; {@code also} are fields set
     * in the same step.
     */
    CompletableFuture<StorageResult> add(String namespace, String key, String field, long delta, long floor, @Nullable JsonObject also);

    /**
     * Moves {@code amount} of {@code field} from one record to another in one step, both or neither: refused when the
     * payer's would go below {@code floor}. The result's record is the payer's, {@code other} the payee's.
     */
    CompletableFuture<StorageResult> transfer(String namespace, String from, String to, String field, long amount, long floor,
                                              @Nullable JsonObject alsoFrom, @Nullable JsonObject alsoTo);

    /** Whether it answers, and every namespace it holds with its number of records. */
    CompletableFuture<StorageInfo> info();

    /** Lets go of threads, files and connections once the calls already made are done. */
    void close();
}
