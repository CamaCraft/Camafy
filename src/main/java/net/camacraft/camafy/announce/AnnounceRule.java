package net.camacraft.camafy.announce;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An announcement that follows what a player does (0.1.111): an entry of {@code config/camafy-announcements.json}
 * with {@code "when"} instead of {@code "schedule"}. It says when ({@link Event}, with a filter for some), on what
 * conditions, what is shown (an {@link Announcement}, or one of several {@code "variants"}) and to whom, and may run
 * server commands. Read by {@link #parse}; fired by {@link AnnounceRules}.
 * <pre>{@code
 * {"id": "welcome", "when": "first_join", "to": "everyone", "delay": 2,
 *  "chat": "&6Welcome to the server, {player}!"}
 * {"id": "motd", "when": "join", "delay": 3, "pick": "day",
 *  "variants": ["&eTip: /spawn takes you home.", "&eTip: crouch and right-click water to drink."]}
 * {"id": "dragon", "when": "kill", "entity": "minecraft:ender_dragon", "to": "network",
 *  "title": "&5{player}", "subtitle": "&dslew the Ender Dragon", "once": true}
 * }</pre>
 */
public record AnnounceRule(String id, Event event, List<String> filter, Target to, @Nullable String permission, boolean permissionNegated,
                           int level, List<String> dimensions, boolean once, int cooldownSeconds, int sharedCooldownSeconds, double chance,
                           int delayTicks, Pick pick, List<Announcement> variants, List<String> commands) {

    /** What a rule follows. */
    public enum Event {
        /** The first time a player joins this server, or the network when the servers share storage. */
        FIRST_JOIN("first_join"),
        /** Every time a player joins (the first time too). */
        /** The first time a player joins this server, though not the network's first (0.1.138). */
        FIRST_SERVER_JOIN("first_server_join"),
        JOIN("join"),
        /** A player leaves (shown to the others: {@code "to": "everyone"} or {@code "network"}). */
        LEAVE("leave"),
        /** A player earns an advancement ({@code "advancement"}: ids, {@code minecraft:story/*}); recipe unlocks never count. */
        ADVANCEMENT("advancement"),
        /** A player dies. */
        DEATH("death"),
        /** A player kills a living thing ({@code "entity"}: type ids, {@code #tags}, {@code player}). */
        KILL("kill"),
        /** A player enters another dimension (the {@code "dimension"} condition is the one entered). */
        DIMENSION("dimension"),
        /** A player runs a command ({@code "command"}: its first word, {@code spawn}). */
        COMMAND("command");

        public final String id;

        Event(String id) {
            this.id = id;
        }

        @Nullable
        public static Event byId(String s) {
            for (Event e : values()) if (e.id.equalsIgnoreCase(s.trim())) return e;
            return null;
        }
    }

    /** Who is shown it. */
    public enum Target {
        /** The player the event happened to. */
        PLAYER("player"),
        /** Every player of this server. */
        EVERYONE("everyone"),
        /** Every player of this server but that player. */
        OTHERS("others"),
        /** Every player of every server of the network (this server alone without one). */
        NETWORK("network");

        public final String id;

        Target(String id) {
            this.id = id;
        }

        @Nullable
        public static Target byId(String s) {
            for (Target t : values()) if (t.id.equalsIgnoreCase(s.trim())) return t;
            return null;
        }
    }

    /** Which of several variants is shown. */
    public enum Pick {
        /** Any one. */
        RANDOM("random"),
        /** One per day of the server's time zone, the next one the next day (a message of the day). */
        DAY("day"),
        /** Each in turn. */
        CYCLE("cycle");

        public final String id;

        Pick(String id) {
            this.id = id;
        }

        @Nullable
        public static Pick byId(String s) {
            for (Pick p : values()) if (p.id.equalsIgnoreCase(s.trim())) return p;
            return null;
        }
    }

    /** Every placeholder a text may hold. */
    public static final Set<String> PLACEHOLDERS = Set.of("player", "uuid", "online", "max", "server", "dimension", "x", "y", "z",
            "advancement", "death", "killer", "entity", "victim", "command", "date", "time", "network_online");
    /** The placeholders the server list's text may hold (0.1.134): counts, the room, the server's name, the date and time. */
    public static final Set<String> SERVER_LIST_PLACEHOLDERS = Set.of("online", "max", "server", "network_online", "date", "time");
    /**
     * The placeholders a command may hold: names, numbers and ids the server knows, never text a player chose (a name
     * tag, a death message, the command they typed), which could change what the command does.
     */
    public static final Set<String> COMMAND_SAFE = Set.of("player", "uuid", "online", "max", "server", "dimension", "x", "y", "z",
            "entity", "date", "time", "network_online");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_]+)}");
    private static final Set<String> KEYS = Set.of("id", "when", "to", "permission", "level", "dimension", "once", "cooldown",
            "sharedCooldown", "chance", "enabled", "delay", "pick", "variants", "commands", "advancement", "entity", "command",
            // the announcement's own
            "chat", "title", "subtitle", "actionbar", "countdown", "countdownText", "color", "sound", "volume", "pitch", "network");

    /** What a rule's event filter looks at, by event. */
    @Nullable
    static String filterKey(Event event) {
        return switch (event) {
            case ADVANCEMENT -> "advancement";
            case KILL -> "entity";
            case COMMAND -> "command";
            default -> null;
        };
    }

    /**
     * A rule from an entry of the file (one with {@code "when"}); null when it can't be one. What is wrong goes into
     * {@code problems}, as "a key: why".
     */
    @Nullable
    public static AnnounceRule parse(String id, JsonObject o, List<String> problems) {
        String when = str(o, "when", "");
        Event event = Event.byId(when);
        if (event == null) {
            problems.add("\"when\" is first_join, first_server_join, join, leave, advancement, death, kill, dimension or command, not \"" + when + "\"");
            return null;
        }
        for (String key : o.keySet()) {
            if (!key.startsWith("_") && !KEYS.contains(key)) problems.add("\"" + key + "\" means nothing here (a key starting with _ is a comment)");
        }
        if (o.has("enabled") && o.get("enabled").isJsonPrimitive() && !o.get("enabled").getAsBoolean()) return null;  // 0.1.138: switched off
        String fk = filterKey(event);
        for (String key : new String[] {"advancement", "entity", "command"}) {
            if (o.has(key) && !key.equals(fk)) problems.add("\"" + key + "\" only goes with \"when\": \"" + (key.equals("entity") ? "kill" : key) + "\"");
        }
        List<String> filter = fk == null ? List.of() : lower(strings(o.get(fk)));
        if (event == Event.COMMAND) {
            List<String> stripped = new ArrayList<>();
            for (String c : filter) stripped.add(c.startsWith("/") ? c.substring(1) : c);
            filter = stripped;
        }

        Target to = Target.PLAYER;
        String t = str(o, "to", "");
        if (!t.isEmpty()) {
            to = Target.byId(t);
            if (to == null) {
                problems.add("\"to\" is player, everyone, others or network, not \"" + t + "\"");
                to = Target.PLAYER;
            }
        }
        if (event == Event.LEAVE && to == Target.PLAYER) problems.add("a leave rule shown to the player who leaves is never seen: \"to\": \"everyone\" or \"network\"");

        String permission = null;
        boolean negated = false;
        String perm = str(o, "permission", "").trim();
        if (!perm.isEmpty()) {
            negated = perm.startsWith("!");
            permission = (negated ? perm.substring(1) : perm).trim().toLowerCase(Locale.ROOT);
            if (!permission.matches("[a-z0-9_]+(\\.[a-z0-9_]+)*")) {
                problems.add("\"permission\" is a name of lower-case letters, digits, _ and dots (it becomes camafy.announce.<name>), not \"" + perm + "\"");
                permission = null;
            }
        }
        int level = (int) Math.max(0, Math.min(4, num(o, "level", 0)));
        double chance = Math.max(0, Math.min(1, num(o, "chance", 1)));
        int delay = (int) Math.round(Math.max(0, Math.min(3600, num(o, "delay", 0))) * 20);
        int cooldown = (int) Math.max(0, Math.min(31_536_000, num(o, "cooldown", 0)));
        int shared = (int) Math.max(0, Math.min(31_536_000, num(o, "sharedCooldown", 0)));
        boolean once = o.has("once") && o.get("once").isJsonPrimitive() && o.get("once").getAsBoolean();

        Pick pick = Pick.RANDOM;
        String p = str(o, "pick", "");
        if (!p.isEmpty()) {
            pick = Pick.byId(p);
            if (pick == null) {
                problems.add("\"pick\" is random, day or cycle, not \"" + p + "\"");
                pick = Pick.RANDOM;
            }
        }
        List<Announcement> variants = new ArrayList<>();
        boolean network = to == Target.NETWORK;
        if (o.has("variants")) {
            if (!o.get("variants").isJsonArray()) problems.add("\"variants\" is a list of texts or announcements");
            else {
                int n = 0;
                for (JsonElement v : o.getAsJsonArray("variants")) {
                    n++;
                    List<String> vp = new ArrayList<>();
                    Announcement a = Announcement.fromJson(v, vp);
                    for (String x : vp) problems.add("variant " + n + ": " + x);
                    if (a != null) variants.add(as(a, network));
                }
            }
        }
        List<String> own = new ArrayList<>();
        Announcement self = Announcement.fromJson(o, own);
        problems.addAll(own);
        if (self != null) variants.add(0, as(self, network));

        List<String> commands = new ArrayList<>();
        for (String c : strings(o.get("commands"))) {
            String cmd = c.trim().startsWith("/") ? c.trim().substring(1) : c.trim();
            if (cmd.isEmpty()) continue;
            List<String> unsafe = new ArrayList<>();
            for (String ph : placeholders(cmd)) if (!COMMAND_SAFE.contains(ph)) unsafe.add("{" + ph + "}");
            if (!unsafe.isEmpty()) {
                problems.add("the command \"" + cmd + "\" is left out: " + String.join(", ", unsafe)
                        + " may hold text a player chose; a command takes " + COMMAND_SAFE.stream().sorted().map(s -> "{" + s + "}").toList());
                continue;
            }
            commands.add(cmd);
        }
        for (Announcement a : variants) {
            for (String text : List.of(a.chat(), a.title(), a.subtitle(), a.actionbar(), a.countdownText())) {
                for (String ph : placeholders(text)) if (!PLACEHOLDERS.contains(ph)) problems.add("{" + ph + "} is no placeholder (they are " + PLACEHOLDERS.stream().sorted().toList() + ")");
            }
        }
        if (variants.isEmpty() && commands.isEmpty()) {
            problems.add("it shows nothing and runs nothing (give chat, title, subtitle, actionbar, countdown, variants or commands)");
            return null;
        }
        return new AnnounceRule(id, event, filter, to, permission, negated, level, lower(strings(o.get("dimension"))), once, cooldown, shared,
                chance, delay, pick, List.copyOf(variants), List.copyOf(commands));
    }

    private static Announcement as(Announcement a, boolean network) {
        return a.network() == network ? a : network ? new Announcement(a.chat(), a.title(), a.subtitle(), a.actionbar(), a.countdown(),
                a.countdownText(), a.color(), a.sound(), a.volume(), a.pitch(), true) : a.local();
    }

    /**
     * Whether the event's filter lets {@code subject} through (an advancement's id, an entity's type, a command's first
     * word); {@code hasTag} answers a {@code #tag} entry (the tag's id without the #).
     */
    public boolean filterMatches(@Nullable String subject, java.util.function.Predicate<String> hasTag) {
        if (filter.isEmpty()) return true;
        if (subject == null) return false;
        String s = subject.toLowerCase(Locale.ROOT);
        for (String f : filter) {
            if (f.startsWith("#")) {
                if (hasTag != null && hasTag.test(f.substring(1))) return true;
            } else if (f.endsWith("*")) {
                if (s.startsWith(f.substring(0, f.length() - 1))) return true;
            } else if (f.equals(s) || (!f.contains(":") && s.equals("minecraft:" + f))) {
                return true;
            }
        }
        return false;
    }

    /** The {@code {name}} placeholders in a text. */
    public static List<String> placeholders(@Nullable String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** A text with its placeholders filled ({@code values} by name; one with no value is left as it is). */
    public static String fill(String text, Map<String, String> values) {
        if (text == null || text.isEmpty()) return text == null ? "" : text;
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String v = values.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v != null ? v : m.group()));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** One line for {@code /announce rules}. */
    public String describe() {
        StringBuilder b = new StringBuilder("on ").append(event.id);
        if (!filter.isEmpty()) b.append(' ').append(filter);
        b.append(", to ").append(to.id);
        if (permission != null) b.append(", ").append(permissionNegated ? "without " : "with ").append("camafy.announce.").append(permission);
        if (level > 0) b.append(", operator level ").append(level);
        if (!dimensions.isEmpty()) b.append(", in ").append(dimensions);
        if (once) b.append(", once per player");
        if (cooldownSeconds > 0) b.append(", every ").append(cooldownSeconds).append(" s at most per player");
        if (sharedCooldownSeconds > 0) b.append(", every ").append(sharedCooldownSeconds).append(" s at most");
        if (chance < 1) b.append(", ").append(Math.round(chance * 100)).append("% of the time");
        if (delayTicks > 0) b.append(", after ").append(delayTicks / 20.0).append(" s");
        if (variants.size() > 1) b.append(", one of ").append(variants.size()).append(" (").append(pick.id).append(')');
        if (!commands.isEmpty()) b.append(", runs ").append(commands.size()).append(" command(s)");
        return b.toString();
    }

    // ------------------------------------------------------------------ JSON helpers

    static String str(JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    static double num(JsonObject o, String key, double fallback) {
        JsonElement e = o.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsDouble() : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** A text or a list of texts as a list. */
    static List<String> strings(@Nullable JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e == null || e.isJsonNull()) return out;
        if (e.isJsonPrimitive()) {
            if (!e.getAsString().isBlank()) out.add(e.getAsString().trim());
        } else if (e.isJsonArray()) {
            for (JsonElement x : (JsonArray) e) if (x.isJsonPrimitive() && !x.getAsString().isBlank()) out.add(x.getAsString().trim());
        }
        return out;
    }

    private static List<String> lower(List<String> in) {
        List<String> out = new ArrayList<>(in.size());
        for (String s : in) out.add(s.toLowerCase(Locale.ROOT));
        return out;
    }
}
