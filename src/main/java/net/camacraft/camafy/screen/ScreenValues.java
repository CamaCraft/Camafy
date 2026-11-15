package net.camacraft.camafy.screen;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The values of a screen's inputs as the server holds them: a text input's text, a toggle's boolean, a choice's
 * option id, a slider's number. Every value here was checked against the input's declared limits before it got in.
 *
 * @since 0.1.95
 */
public final class ScreenValues {
    public static final ScreenValues EMPTY = new ScreenValues(Map.of());

    private final Map<String, Object> values;

    ScreenValues(Map<String, Object> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public boolean has(String id) {
        return values.containsKey(id);
    }

    public Set<String> ids() {
        return values.keySet();
    }

    /** The value as text: a text, an option id, "true"/"false", a number without a needless ".0". */
    public String text(String id) {
        return text(id, "");
    }

    public String text(String id, String fallback) {
        Object v = values.get(id);
        if (v == null) return fallback;
        return v instanceof Double d ? number(d) : String.valueOf(v);
    }

    public boolean bool(String id) {
        Object v = values.get(id);
        return v instanceof Boolean b ? b : v != null && "true".equals(String.valueOf(v));
    }

    public double number(String id, double fallback) {
        Object v = values.get(id);
        if (v instanceof Number n) return n.doubleValue();
        try {
            return v == null ? fallback : Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** A choice's option id (the same as {@link #text}). */
    public String option(String id) {
        return text(id);
    }

    @Nullable
    public Object raw(String id) {
        return values.get(id);
    }

    public Map<String, Object> asMap() {
        return values;
    }

    static String number(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        return String.valueOf(d);
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
