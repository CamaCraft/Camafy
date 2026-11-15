package net.camacraft.camafy.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The records the storage layer sends over the server network (0.1.98), under the topic {@value #TOPIC}: a request
 * names an operation and its data ({@code {"op": "add", "ns": ..., "key": ..., "field": ..., "delta": ..., "floor": ...,
 * "rid": ...}}), an answer a status and a record, a notice a changed record. Typed data only: nothing in them is ever
 * run, and the hub checks every name and number as it checks a client's packet.
 */
final class StorageWire {
    static final String TOPIC = "camafy:storage";

    private StorageWire() {}

    // ------------------------------------------------------------------ records

    static JsonObject record(StoredRecord r) {
        JsonObject o = new JsonObject();
        o.addProperty("ns", r.namespace());
        o.addProperty("key", r.key());
        if (r.exists()) {
            o.add("value", r.raw());
            o.addProperty("version", r.version());
            o.addProperty("updated", r.updated());
        }
        return o;
    }

    /** A record from its JSON; null when it isn't one. */
    @Nullable
    static StoredRecord record(@Nullable JsonElement e) {
        if (e == null || !e.isJsonObject()) return null;
        JsonObject o = e.getAsJsonObject();
        String ns = StorageNames.namespace(str(o, "ns")), key = StorageNames.key(str(o, "key"));
        if (ns == null || key == null) return null;
        JsonElement v = o.get("value");
        if (v == null || !v.isJsonObject()) return StoredRecord.absent(ns, key);
        long version = num(o, "version", 0);
        if (version < 1) return null;
        return StoredRecord.of(ns, key, v.getAsJsonObject(), version, num(o, "updated", 0));
    }

    // ------------------------------------------------------------------ answers

    static JsonObject result(StorageResult r) {
        JsonObject o = new JsonObject();
        o.addProperty("status", r.status().name());
        if (!r.message().isEmpty()) o.addProperty("message", r.message());
        o.add("record", record(r.record()));
        if (r.other() != null) o.add("other", record(r.other()));
        return o;
    }

    static StorageResult result(JsonObject o, String ns, String key) {
        StorageResult.Status status = status(str(o, "status"));
        StoredRecord record = record(o.get("record"));
        if (record == null || !record.namespace().equals(ns)) record = StoredRecord.absent(ns, key);
        return new StorageResult(status, record, str(o, "message"), record(o.get("other")));
    }

    static JsonObject keys(StorageKeys k) {
        JsonObject o = new JsonObject();
        o.addProperty("status", k.status().name());
        if (!k.message().isEmpty()) o.addProperty("message", k.message());
        JsonArray a = new JsonArray();
        for (String key : k.keys()) a.add(key);
        o.add("keys", a);
        o.addProperty("more", k.more());
        return o;
    }

    static StorageKeys keys(JsonObject o) {
        List<String> keys = new ArrayList<>();
        JsonElement a = o.get("keys");
        if (a != null && a.isJsonArray()) {
            for (JsonElement e : a.getAsJsonArray()) {
                String k = e.isJsonPrimitive() ? StorageNames.key(e.getAsString()) : null;
                if (k != null) keys.add(k);
            }
        }
        JsonElement more = o.get("more");
        return new StorageKeys(status(str(o, "status")), keys, more != null && more.isJsonPrimitive() && more.getAsBoolean(), str(o, "message"));
    }

    static JsonObject info(StorageInfo i) {
        JsonObject o = new JsonObject();
        o.addProperty("status", i.status().name());
        if (!i.message().isEmpty()) o.addProperty("message", i.message());
        o.addProperty("backend", i.backend());
        o.addProperty("millis", i.millis());
        JsonObject counts = new JsonObject();
        i.counts().forEach(counts::addProperty);
        o.add("counts", counts);
        return o;
    }

    static StorageInfo info(JsonObject o) {
        Map<String, Long> counts = new LinkedHashMap<>();
        JsonElement c = o.get("counts");
        if (c != null && c.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : c.getAsJsonObject().entrySet()) {
                String ns = StorageNames.namespace(e.getKey());
                if (ns != null && e.getValue().isJsonPrimitive()) counts.put(ns, e.getValue().getAsLong());
            }
        }
        return new StorageInfo(status(str(o, "status")), str(o, "message"), str(o, "backend"), counts, num(o, "millis", 0));
    }

    static StorageResult.Status status(String name) {
        try {
            return StorageResult.Status.valueOf(name);
        } catch (IllegalArgumentException e) {
            return StorageResult.Status.FAILED;
        }
    }

    // ------------------------------------------------------------------ plain reads of untrusted JSON

    static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    static long num(JsonObject o, String key, long fallback) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return fallback;
        try {
            return e.getAsJsonPrimitive().getAsBigDecimal().longValueExact();
        } catch (ArithmeticException | NumberFormatException ex) {
            return fallback;
        }
    }

    @Nullable
    static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }
}
