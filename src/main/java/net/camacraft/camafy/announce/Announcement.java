package net.camacraft.camafy.announce;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.BossEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One announcement (0.1.108): any of a chat line, a title with its subtitle, an action bar line and a boss bar that
 * counts down, with a sound, to this server's players or to the whole network. Texts take {@code &} colour codes
 * ({@code &6gold}, {@code &l} bold, {@code &r} reset) and {@code \n} for a new chat line; a countdown's text takes
 * {@code {time}} for what is left. In a file:
 * <pre>{@code
 * {"chat": "&6The Armory opens in 10 minutes at spawn!",
 *  "title": "&6Armory", "subtitle": "&eOpens in 10 minutes",
 *  "actionbar": "&eHead to spawn",
 *  "countdown": 600, "countdownText": "&6Armory opens in {time}", "color": "yellow",
 *  "sound": "minecraft:block.note_block.bell", "volume": 1.0, "pitch": 1.0,
 *  "network": true}
 * }</pre>
 * A plain string where an announcement is expected is a chat line with the default sound.
 */
public record Announcement(String chat, String title, String subtitle, String actionbar, int countdown, String countdownText,
                           BossEvent.BossBarColor color, @Nullable ResourceLocation sound, float volume, float pitch, boolean network) {

    public static final ResourceLocation NO_SOUND = new ResourceLocation("camafy", "none");

    /** A chat line, with the default sound, to the network. */
    public static Announcement chat(String text) {
        return new Announcement(text, "", "", "", 0, "", BossEvent.BossBarColor.YELLOW, null, 1f, 1f, true);
    }

    public boolean isEmpty() {
        return chat.isBlank() && title.isBlank() && subtitle.isBlank() && actionbar.isBlank() && countdown <= 0;
    }

    /** The same announcement with {@code {key}} replaced by each value in every text. */
    public Announcement with(Map<String, String> values) {
        return new Announcement(fill(chat, values), fill(title, values), fill(subtitle, values), fill(actionbar, values), countdown,
                fill(countdownText, values), color, sound, volume, pitch, network);
    }

    public Announcement local() {
        return new Announcement(chat, title, subtitle, actionbar, countdown, countdownText, color, sound, volume, pitch, false);
    }

    private static String fill(String text, Map<String, String> values) {
        if (text == null || text.isEmpty() || values == null) return text == null ? "" : text;
        String out = text;
        for (Map.Entry<String, String> e : values.entrySet()) out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        return out;
    }

    /** The text with {@code &} codes as the game's own, as a component (the game draws those codes in any text). */
    public static Component text(String raw) {
        if (raw == null) return Component.empty();
        return Component.literal(raw.replaceAll("&([0-9a-fk-orA-FK-OR])", "§$1").replace("\\n", "\n"));
    }

    // ------------------------------------------------------------------ JSON

    /**
     * An announcement from a file's object, or from a plain string (a chat line); null when it says nothing. Problems
     * (an unknown colour, a sound id that is no id) go into {@code problems}.
     */
    @Nullable
    public static Announcement fromJson(@Nullable JsonElement el, List<String> problems) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonPrimitive()) {
            String s = el.getAsString();
            return s.isBlank() ? null : chat(s);
        }
        if (!el.isJsonObject()) {
            problems.add("an announcement is a text or an object");
            return null;
        }
        JsonObject o = el.getAsJsonObject();
        BossEvent.BossBarColor color = BossEvent.BossBarColor.YELLOW;
        String c = str(o, "color", "");
        if (!c.isEmpty()) {
            BossEvent.BossBarColor found = null;
            for (BossEvent.BossBarColor v : BossEvent.BossBarColor.values()) if (v.getName().equalsIgnoreCase(c.trim())) found = v;
            if (found == null) problems.add("\"color\" is pink, blue, red, green, yellow, purple or white, not " + c);
            else color = found;
        }
        ResourceLocation sound = null;
        String s = str(o, "sound", "");
        if (s.equalsIgnoreCase("none") || s.equalsIgnoreCase("off")) sound = NO_SOUND;
        else if (!s.isEmpty()) {
            sound = ResourceLocation.tryParse(s);
            if (sound == null) problems.add("\"sound\" is a sound's id, not " + s);
        }
        int countdown = (int) Math.max(0, Math.min(86_400, num(o, "countdown", 0)));
        Announcement a = new Announcement(str(o, "chat", ""), str(o, "title", ""), str(o, "subtitle", ""), str(o, "actionbar", ""), countdown,
                str(o, "countdownText", ""), color, sound, (float) Math.max(0, Math.min(10, num(o, "volume", 1))),
                (float) Math.max(0.5, Math.min(2, num(o, "pitch", 1))), !o.has("network") || o.get("network").getAsBoolean());
        return a.isEmpty() ? null : a;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        if (!chat.isEmpty()) o.addProperty("chat", chat);
        if (!title.isEmpty()) o.addProperty("title", title);
        if (!subtitle.isEmpty()) o.addProperty("subtitle", subtitle);
        if (!actionbar.isEmpty()) o.addProperty("actionbar", actionbar);
        if (countdown > 0) {
            o.addProperty("countdown", countdown);
            if (!countdownText.isEmpty()) o.addProperty("countdownText", countdownText);
            o.addProperty("color", color.getName());
        }
        if (sound != null) o.addProperty("sound", sound.equals(NO_SOUND) ? "none" : sound.toString());
        if (volume != 1f) o.addProperty("volume", volume);
        if (pitch != 1f) o.addProperty("pitch", pitch);
        o.addProperty("network", network);
        return o;
    }

    private static String str(JsonObject o, String key, String fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static double num(JsonObject o, String key, double fallback) {
        JsonElement e = o.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsDouble() : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
