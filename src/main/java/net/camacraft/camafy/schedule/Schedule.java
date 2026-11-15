package net.camacraft.camafy.schedule;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When something is open (0.1.108): a list of windows, each a start and a length, in the time zone of
 * {@link ScheduleConfig#zone()} (the server's own, {@code [schedules] timeZone}). A window repeats every week on a
 * weekday, every day, or happens once on a date:
 * <pre>{@code
 * {"windows": [
 *   {"day": "saturday", "time": "18:00", "duration": "2h"},
 *   {"days": ["monday", "wednesday"], "time": "12:30", "duration": "45m"},
 *   {"day": "daily", "time": "20:00", "duration": "1h30m"},
 *   {"date": "2026-12-24", "time": "19:00", "duration": "3h"}
 * ]}
 * }</pre>
 * A schedule with no windows is always open ({@link #ALWAYS}); a window without a duration is a moment (an
 * announcement's time). Shops (CamaCraft Economy) and scheduled announcements ({@code announce}) read it. Pure Java,
 * any thread.
 */
public final class Schedule {
    public static final Schedule ALWAYS = new Schedule(List.of());
    private static final Pattern DURATION = Pattern.compile("(?i)\\s*(?:(\\d+)\\s*d)?\\s*(?:(\\d+)\\s*h)?\\s*(?:(\\d+)\\s*m)?\\s*(?:(\\d+)\\s*s)?\\s*");
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH);

    /** One kind of opening: the weekdays it repeats on (empty for a date), or the date; the time of day; how long. */
    public record Rule(List<DayOfWeek> days, @Nullable LocalDate date, LocalTime time, Duration duration) {
        public boolean once() {
            return date != null;
        }
    }

    /** One opening: from {@code start} (inclusive) to {@code end} (exclusive). */
    public record Window(Instant start, Instant end) {
        public boolean contains(Instant t) {
            return !t.isBefore(start) && t.isBefore(end);
        }

        /** A key for this opening: the minute it starts, since the epoch. */
        public long id() {
            return start.getEpochSecond() / 60;
        }
    }

    private final List<Rule> rules;

    private Schedule(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    public static Schedule of(List<Rule> rules) {
        return rules == null || rules.isEmpty() ? ALWAYS : new Schedule(rules);
    }

    public List<Rule> rules() {
        return rules;
    }

    /** Whether it is always open (no windows). */
    public boolean always() {
        return rules.isEmpty();
    }

    // ------------------------------------------------------------------ reading

    /**
     * Reads a schedule ({@code {"windows": [...]}}, or the list itself); null or absent is {@link #ALWAYS}. What can't
     * be read is named in {@code problems} and left out.
     */
    public static Schedule parse(@Nullable JsonElement json, List<String> problems) {
        if (json == null || json.isJsonNull()) return ALWAYS;
        JsonArray list;
        if (json.isJsonArray()) list = json.getAsJsonArray();
        else if (json.isJsonObject() && json.getAsJsonObject().has("windows") && json.getAsJsonObject().get("windows").isJsonArray()) {
            list = json.getAsJsonObject().getAsJsonArray("windows");
        } else {
            problems.add("a schedule is {\"windows\": [...]}");
            return ALWAYS;
        }
        List<Rule> rules = new ArrayList<>();
        int n = 0;
        for (JsonElement el : list) {
            n++;
            String where = "window " + n;
            if (!el.isJsonObject()) {
                problems.add(where + " is not an object");
                continue;
            }
            Rule r = rule(el.getAsJsonObject(), where, problems);
            if (r != null) rules.add(r);
        }
        return of(rules);
    }

    @Nullable
    private static Rule rule(JsonObject o, String where, List<String> problems) {
        LocalTime time;
        try {
            time = LocalTime.parse(str(o, "time", "00:00"));
        } catch (DateTimeParseException e) {
            problems.add(where + ": \"time\" is HH:MM (24 hours), not " + o.get("time"));
            return null;
        }
        Duration duration = Duration.ZERO;
        if (o.has("duration")) {
            duration = duration(str(o, "duration", ""));
            if (duration == null) {
                problems.add(where + ": \"duration\" is like 2h, 90m or 1h30m, not " + o.get("duration"));
                return null;
            }
        }
        if (o.has("date")) {
            try {
                return new Rule(List.of(), LocalDate.parse(str(o, "date", "")), time, duration);
            } catch (DateTimeParseException e) {
                problems.add(where + ": \"date\" is YYYY-MM-DD, not " + o.get("date"));
                return null;
            }
        }
        List<String> names = new ArrayList<>();
        if (o.has("day")) names.add(str(o, "day", ""));
        if (o.has("days") && o.get("days").isJsonArray()) for (JsonElement d : o.getAsJsonArray("days")) names.add(d.getAsString());
        if (names.isEmpty()) {
            problems.add(where + ": give a \"day\" (a weekday or daily), \"days\" or a \"date\"");
            return null;
        }
        List<DayOfWeek> days = new ArrayList<>();
        for (String name : names) {
            String d = name.trim().toUpperCase(Locale.ROOT);
            if (d.equals("DAILY") || d.equals("EVERYDAY") || d.equals("EVERY DAY") || d.equals("*")) {
                days = new ArrayList<>(List.of(DayOfWeek.values()));
                break;
            }
            try {
                DayOfWeek day = DayOfWeek.valueOf(d);
                if (!days.contains(day)) days.add(day);
            } catch (IllegalArgumentException e) {
                problems.add(where + ": \"" + name + "\" is no weekday (monday ... sunday, or daily)");
                return null;
            }
        }
        return new Rule(days, null, time, duration);
    }

    /** {@code 2h}, {@code 90m}, {@code 1h30m}, {@code 1d}, {@code 45s}, a bare number of minutes; null when it is none. */
    @Nullable
    public static Duration duration(String text) {
        if (text == null || text.isBlank()) return null;
        String t = text.trim();
        if (t.matches("\\d+")) return Duration.ofMinutes(Long.parseLong(t));
        Matcher m = DURATION.matcher(t);
        if (!m.matches() || (m.group(1) == null && m.group(2) == null && m.group(3) == null && m.group(4) == null)) return null;
        Duration d = Duration.ZERO;
        if (m.group(1) != null) d = d.plusDays(Long.parseLong(m.group(1)));
        if (m.group(2) != null) d = d.plusHours(Long.parseLong(m.group(2)));
        if (m.group(3) != null) d = d.plusMinutes(Long.parseLong(m.group(3)));
        if (m.group(4) != null) d = d.plusSeconds(Long.parseLong(m.group(4)));
        return d;
    }

    /** The schedule as it is written in a file. */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        JsonArray list = new JsonArray();
        for (Rule r : rules) {
            JsonObject w = new JsonObject();
            if (r.once()) w.addProperty("date", r.date().toString());
            else if (r.days().size() == 7) w.addProperty("day", "daily");
            else if (r.days().size() == 1) w.addProperty("day", r.days().get(0).name().toLowerCase(Locale.ROOT));
            else {
                JsonArray days = new JsonArray();
                for (DayOfWeek d : r.days()) days.add(d.name().toLowerCase(Locale.ROOT));
                w.add("days", days);
            }
            w.addProperty("time", r.time().toString());
            if (!r.duration().isZero()) w.addProperty("duration", shortDuration(r.duration()));
            list.add(w);
        }
        o.add("windows", list);
        return o;
    }

    // ------------------------------------------------------------------ when

    /** The window open at {@code now}, if any; for {@link #ALWAYS} a window from the epoch to the far future. */
    public Optional<Window> current(Instant now, ZoneId zone) {
        if (always()) return Optional.of(new Window(Instant.EPOCH, Instant.MAX));
        Window best = null;
        for (Rule r : rules) {
            if (r.duration().isZero()) continue;
            for (Instant start : starts(r, now.minus(r.duration()), now, zone)) {
                Window w = new Window(start, start.plus(r.duration()));
                if (w.contains(now) && (best == null || w.end().isAfter(best.end()))) best = w;
            }
        }
        return Optional.ofNullable(best);
    }

    /** The first window that starts after {@code now} (strictly), if any. */
    public Optional<Window> next(Instant now, ZoneId zone) {
        if (always()) return Optional.empty();
        Window best = null;
        for (Rule r : rules) {
            for (Instant start : starts(r, now.plusNanos(1), now.plus(Duration.ofDays(8)), zone)) {
                if (best == null || start.isBefore(best.start())) best = new Window(start, start.plus(r.duration()));
                break;
            }
            if (r.once()) {
                Instant at = ZonedDateTime.of(r.date(), r.time(), zone).toInstant();
                if (at.isAfter(now) && (best == null || at.isBefore(best.start()))) best = new Window(at, at.plus(r.duration()));
            }
        }
        return Optional.ofNullable(best);
    }

    /** The starts of {@code r} from {@code from} to {@code to} (both inclusive), in order. */
    public static List<Instant> starts(Rule r, Instant from, Instant to, ZoneId zone) {
        List<Instant> out = new ArrayList<>();
        if (to.isBefore(from)) return out;
        if (r.once()) {
            Instant at = ZonedDateTime.of(r.date(), r.time(), zone).toInstant();
            if (!at.isBefore(from) && !at.isAfter(to)) out.add(at);
            return out;
        }
        LocalDate day = ZonedDateTime.ofInstant(from, zone).toLocalDate().minusDays(1);
        LocalDate last = ZonedDateTime.ofInstant(to, zone).toLocalDate().plusDays(1);
        for (; !day.isAfter(last); day = day.plusDays(1)) {
            if (!r.days().contains(day.getDayOfWeek())) continue;
            Instant at = ZonedDateTime.of(day, r.time(), zone).toInstant();
            if (!at.isBefore(from) && !at.isAfter(to)) out.add(at);
        }
        return out;
    }

    // ------------------------------------------------------------------ words

    /** The schedule in a few words: "Saturdays 18:00 for 2h; 24 Dec 2026 19:00 for 3h". */
    public String describe() {
        if (always()) return "always open";
        List<String> parts = new ArrayList<>();
        for (Rule r : rules) {
            String when;
            if (r.once()) when = r.date().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH));
            else if (r.days().size() == 7) when = "daily";
            else {
                List<String> d = new ArrayList<>();
                for (DayOfWeek day : r.days()) d.add(day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + "s");
                when = String.join(", ", d);
            }
            parts.add(when + " " + r.time() + (r.duration().isZero() ? "" : " for " + shortDuration(r.duration())));
        }
        return String.join("; ", parts);
    }

    /** A moment as a player reads it, in the schedule's zone: "Sat 21 Nov 18:00". */
    public static String at(Instant t, ZoneId zone) {
        return ZonedDateTime.ofInstant(t, zone).format(SHOWN);
    }

    /** A length as a player reads it: "2d 3h", "1h 20m", "45m", "30s". */
    public static String span(Duration d) {
        long s = Math.max(0, d.getSeconds());
        long days = s / 86400, hours = s % 86400 / 3600, minutes = s % 3600 / 60;
        if (days > 0) return days + "d" + (hours > 0 ? " " + hours + "h" : "");
        if (hours > 0) return hours + "h" + (minutes > 0 ? " " + minutes + "m" : "");
        if (minutes > 0) return minutes + "m";
        return s + "s";
    }

    /** A duration as a file holds it: "2h", "1h30m", "45m". */
    public static String shortDuration(Duration d) {
        long s = d.getSeconds();
        StringBuilder b = new StringBuilder();
        if (s >= 86400) {
            b.append(s / 86400).append('d');
            s %= 86400;
        }
        if (s >= 3600) {
            b.append(s / 3600).append('h');
            s %= 3600;
        }
        if (s >= 60) {
            b.append(s / 60).append('m');
            s %= 60;
        }
        if (s > 0 || b.length() == 0) b.append(s).append('s');
        return b.toString();
    }

    private static String str(JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }
}
