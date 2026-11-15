package net.camacraft.camafy.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * The arithmetic of {@code add} and {@code transfer}, the same for every backend that keeps records itself (the folder
 * and the database), so they can't disagree (0.1.98).
 */
final class Mutations {
    private Mutations() {}

    /** A new value, or why there is none ({@code status} not OK; {@code number} is the field's present value). */
    record Computed(StorageResult.Status status, @Nullable JsonObject value, long number, String message) {
        boolean ok() {
            return status == StorageResult.Status.OK;
        }
    }

    /** Thrown when a field that must be a whole number isn't. */
    static final class NotANumber extends Exception {
        NotANumber(String message) {
            super(message);
        }
    }

    /** The whole number in {@code field} of {@code value} (0 when either is missing). */
    static long number(@Nullable JsonObject value, String field) throws NotANumber {
        if (value == null) return 0;
        JsonElement e = value.get(field);
        if (e == null || e.isJsonNull()) return 0;
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new NotANumber("'" + field + "' isn't a number");
        try {
            return e.getAsJsonPrimitive().getAsBigDecimal().longValueExact();
        } catch (ArithmeticException | NumberFormatException ex) {
            throw new NotANumber("'" + field + "' isn't a whole number");
        }
    }

    /** {@code current} (a copy, or a new object) with {@code delta} added to {@code field} and {@code also} set. */
    static Computed add(@Nullable JsonObject current, String field, long delta, long floor, @Nullable JsonObject also) {
        long before;
        try {
            before = number(current, field);
        } catch (NotANumber e) {
            return new Computed(StorageResult.Status.REFUSED, null, 0, e.getMessage());
        }
        long after;
        try {
            after = Math.addExact(before, delta);
        } catch (ArithmeticException e) {
            return new Computed(StorageResult.Status.REFUSED, null, before, "'" + field + "' would be too large");
        }
        if (after < floor) {
            return new Computed(StorageResult.Status.BELOW_FLOOR, null, before, "'" + field + "' would go below " + floor + " (it is " + before + ")");
        }
        JsonObject next = current == null ? new JsonObject() : current.deepCopy();
        if (also != null) {
            for (Map.Entry<String, JsonElement> e : also.entrySet()) {
                if (!e.getKey().equals(field)) next.add(e.getKey(), e.getValue().deepCopy());
            }
        }
        next.addProperty(field, after);
        return new Computed(StorageResult.Status.OK, next, after, "");
    }

    /** The value's size as stored (UTF-8 bytes of its JSON). */
    static int size(JsonObject value) {
        return value.toString().getBytes(StandardCharsets.UTF_8).length;
    }
}
