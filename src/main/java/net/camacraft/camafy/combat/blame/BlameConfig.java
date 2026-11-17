package net.camacraft.camafy.combat.blame;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The settings of {@code config/camafy-killcredit.json} ({@link KillCredit}): which victims count, and per hazard kind
 * whether it is blamed, for how long after it was made, how near a victim must be, and the extra blocks and damage
 * types a pack adds to it; a kind of the pack's own (a mod's spike block) is a new entry with its blocks and damage
 * types. {@code messages} rewords a death message ("%1$s" the victim, "%2$s" the culprit).
 */
public final class BlameConfig {
    /** One hazard kind. {@code radius} is how far (blocks, sideways) a victim may be from where it was made. */
    public record Kind(String id, boolean enabled, int seconds, int radius, List<ResourceLocation> damageTypes,
                       List<ResourceLocation> blocks) {
        int ticks() {
            return Math.max(1, seconds) * 20;
        }
    }

    /** Built-in kinds and their defaults: seconds, radius. */
    private static final Object[][] BUILT_IN = {
            {KillCredit.LAVA, 60, 8}, {KillCredit.FIRE, 60, 6}, {KillCredit.WATER, 60, 8}, {KillCredit.POWDER_SNOW, 60, 2},
            {KillCredit.CACTUS, 60, 1}, {KillCredit.SWEET_BERRY_BUSH, 60, 1}, {KillCredit.MAGMA, 60, 1},
            {KillCredit.WITHER_ROSE, 60, 1}, {KillCredit.POINTED_DRIPSTONE, 60, 1}, {KillCredit.FALLING, 10, 0},
            {KillCredit.SUFFOCATION, 30, 0}, {KillCredit.TNT, 120, 1}, {KillCredit.BED, 5, 3},
            {KillCredit.RESPAWN_ANCHOR, 5, 3}, {KillCredit.UNDERMINED, 10, 0},
    };

    static final BlameConfig DEFAULTS = new BlameConfig(false, defaults(), Map.of());

    final boolean allVictims;
    final Map<String, Kind> kinds;
    final Map<String, String> messages;

    private BlameConfig(boolean allVictims, Map<String, Kind> kinds, Map<String, String> messages) {
        this.allVictims = allVictims;
        this.kinds = Collections.unmodifiableMap(kinds);
        this.messages = Collections.unmodifiableMap(messages);
    }

    private static Map<String, Kind> defaults() {
        Map<String, Kind> map = new LinkedHashMap<>();
        for (Object[] row : BUILT_IN) {
            String id = (String) row[0];
            map.put(id, new Kind(id, true, (Integer) row[1], (Integer) row[2], List.of(), List.of()));
        }
        return map;
    }

    Kind kind(String id) {
        return kinds.get(id);
    }

    boolean enabled(String id) {
        Kind k = kinds.get(id);
        return k != null && k.enabled();
    }

    /** A config with the victims choice changed (the gametests). */
    BlameConfig withAllVictims(boolean all) {
        return new BlameConfig(all, new LinkedHashMap<>(kinds), new LinkedHashMap<>(messages));
    }

    static BlameConfig fromJsonText(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        String victims = root.has("victims") ? root.get("victims").getAsString().trim().toLowerCase(Locale.ROOT) : "players";
        if (!victims.equals("players") && !victims.equals("all")) {
            throw new IllegalArgumentException("victims must be \"players\" or \"all\", not \"" + victims + "\"");
        }
        Map<String, Kind> kinds = defaults();
        if (root.has("kinds")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("kinds").entrySet()) {
                String id = e.getKey().trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty() || id.startsWith("_")) continue;
                JsonObject o = e.getValue().getAsJsonObject();
                Kind base = kinds.getOrDefault(id, new Kind(id, true, 60, 1, List.of(), List.of()));
                boolean enabled = o.has("enabled") ? o.get("enabled").getAsBoolean() : base.enabled();
                int seconds = o.has("seconds") ? Math.max(1, o.get("seconds").getAsInt()) : base.seconds();
                int radius = o.has("radius") ? Math.max(0, Math.min(16, o.get("radius").getAsInt())) : base.radius();
                kinds.put(id, new Kind(id, enabled, seconds, radius, ids(o, "damage_types"), ids(o, "blocks")));
            }
        }
        Map<String, String> messages = new LinkedHashMap<>();
        if (root.has("messages")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("messages").entrySet()) {
                String text2 = e.getValue().getAsString();
                if (!e.getKey().startsWith("_") && !text2.isBlank()) messages.put(e.getKey().trim().toLowerCase(Locale.ROOT), text2);
            }
        }
        return new BlameConfig(victims.equals("all"), kinds, messages);
    }

    private static List<ResourceLocation> ids(JsonObject o, String key) {
        if (!o.has(key)) return List.of();
        JsonArray array = o.getAsJsonArray(key);
        List<ResourceLocation> out = new ArrayList<>();
        for (JsonElement e : array) {
            ResourceLocation id = ResourceLocation.tryParse(e.getAsString().trim());
            if (id == null) throw new IllegalArgumentException(key + ": \"" + e.getAsString() + "\" is no id");
            out.add(id);
        }
        return List.copyOf(out);
    }

    @Override
    public String toString() {
        long on = kinds.values().stream().filter(Kind::enabled).count();
        return on + " of " + kinds.size() + " hazard kinds blamed, victims " + (allVictims ? "all" : "players")
                + (messages.isEmpty() ? "" : ", " + messages.size() + " reworded messages");
    }

    /** The file written when there is none: every built-in kind at its default. */
    static String defaultFile() {
        StringBuilder b = new StringBuilder();
        b.append("{\n");
        b.append("  \"_help\": \"Camafy's kill credit (patch kill_credit): a kill by a hazard a player made counts as that player's kill, with its own death message. ")
                .append("victims: players (players and the NPCs or bodies standing in for them) or all (mobs too: their XP and player-only loot then drop). ")
                .append("kinds: per hazard enabled, seconds (how long after it was made it is blamed), radius (blocks sideways from where it was made), ")
                .append("blocks (more blocks that count as it when a player places them), damage_types (more damage types it answers for); ")
                .append("a new kind with blocks and damage_types blames a mod's own trap block. ")
                .append("messages: a death message reworded, by message: lava, fire, water, powder_snow, cactus, sweet_berry_bush, magma, wither_rose, ")
                .append("stalagmite, falling_block, falling_anvil, falling_stalactite, suffocation, tnt, bed, respawn_anchor, undermined_fall, ")
                .append("undermined_void, undermined_lava, or a new kind's id (%1$s the victim, %2$s the culprit). /killcredit status|reload.\",\n");
        b.append("  \"victims\": \"players\",\n");
        b.append("  \"kinds\": {\n");
        for (int i = 0; i < BUILT_IN.length; i++) {
            Object[] row = BUILT_IN[i];
            b.append("    \"").append(row[0]).append("\": {\"enabled\": true, \"seconds\": ").append(row[1])
                    .append(", \"radius\": ").append(row[2]).append("}").append(i + 1 < BUILT_IN.length ? ",\n" : "\n");
        }
        b.append("  },\n");
        b.append("  \"messages\": {}\n");
        b.append("}\n");
        return b.toString();
    }
}
