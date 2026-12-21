package net.camacraft.camafy.mob.herd;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The herds file, {@code config/camafy-herds.json} (0.1.112; the flight settings 0.1.114): which mobs form a herd
 * together and how a herd panics, runs and fights back. Written with the defaults below when missing, read when a server starts and with {@code /herds reload}.
 *
 * <p>Each group lists entity ids and {@code #tags} ({@code entities}); an id of a mod that isn't installed is skipped, so
 * the defaults can name other mods' animals. Every setting a group leaves out comes from {@code defaults}. With
 * {@code autoPassive} on, an animal of another mod that no group names, has a panic goal of its own and no attack or
 * target goals is a herd of its own kind with the {@code auto} settings (panic only by default). {@code exclude} names
 * mobs that are never part of a herd.
 */
public final class HerdRules {
    public static final String FILE = "camafy-herds.json";

    /**
     * How a herd member fights back. A chance of 0 never does. {@code babyTaken} (0.1.152, patch {@code herd_baby_carry}):
     * the chance each adult within {@code defendRadius} turns on a player who picks up a baby of its herd with Carry On (at
     * most {@code maxChargers}; only in a herd that fights back at all).
     */
    public record FightBack(double chance, double helperShare, double defendRadius, int maxChargers, double corneredBonus,
                            double defendBabyBonus, float damage, float knockback, int hits, double chargeSpeed,
                            int chargeTicks, double giveUpDistance, double babyTaken) {
    }

    /**
     * How a herd runs (0.1.114): behind a leader or each on its own; how long each member hesitates before it bolts
     * ({@code reactMinTicks} to {@code reactMaxTicks}, plus {@code reactPerBlockTicks} per block from the alarm; a
     * {@code freezeChance} of {@code freezeTicks} more; the hurt one never waits), how much the run's length varies
     * ({@code panicJitter}, a fraction of {@code panicTicks}), how far a follower's own way bends from the leader's
     * ({@code scatterDegrees}), how much it heeds the leader against its own flight ({@code followWeight}) and how much
     * its speed varies ({@code speedJitter}). Since 0.1.138 a member keeps its choice to run or to fight back for at
     * least {@code commitTicks}: one that has bolted is not turned on the attacker by a later alarm before then.
     */
    public record Flight(boolean leader, int reactMinTicks, int reactMaxTicks, double reactPerBlockTicks, double freezeChance,
                         int freezeTicks, double panicJitter, double scatterDegrees, double followWeight, double speedJitter,
                         int commitTicks) {
    }

    /** A herd: who is in it, how far a panic reaches and spreads, how it runs, and how it fights back. */
    public record Group(String id, List<String> entities, double radius, double spreadRadius, int spreadDelayTicks,
                        int spreadSteps, boolean needSight, int panicTicks, double speed, int propagateCooldownTicks,
                        FightBack fightBack, Flight flight) {
    }

    private record Rules(List<Group> groups, Set<ResourceLocation> exclude, boolean autoPassive, Group auto, String source) {
    }

    private static volatile Rules rules;
    /** The group of each entity type, worked out on first ask (null: none). */
    private static final Map<EntityType<?>, Group> BY_TYPE = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Group NONE = new Group("", List.of(), 0, 0, 0, 0, false, 0, 0, 0,
            new FightBack(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), new Flight(false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
    private static String testJson;

    private HerdRules() {}

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Reads the file (writing the defaults first when there is none) and says what it found. */
    public static synchronized String reload() {
        String json;
        String source;
        if (testJson != null) {
            json = testJson;
            source = "a test's rules";
        } else {
            Path file = file();
            try {
                if (!Files.exists(file)) Files.writeString(file, DEFAULT_FILE, StandardCharsets.UTF_8);
                json = Files.readString(file, StandardCharsets.UTF_8);
                source = FILE;
            } catch (Exception e) {
                Camafy.LOGGER.warn("[Camafy] herds: couldn't read {} ({}); the built-in defaults hold", FILE, e.toString());
                json = DEFAULT_FILE;
                source = "the built-in defaults";
            }
        }
        try {
            rules = parse(json, source);
        } catch (Exception e) {
            Camafy.LOGGER.warn("[Camafy] herds: {} doesn't read ({}); the built-in defaults hold", source, e.toString());
            rules = parse(DEFAULT_FILE, "the built-in defaults");
        }
        BY_TYPE.clear();
        Rules r = rules;
        String line = "herds: " + r.groups().size() + " groups from " + r.source() + (r.autoPassive() ? ", other mods' passive animals as herds of their own" : "")
                + (r.exclude().isEmpty() ? "" : ", " + r.exclude().size() + " excluded");
        Camafy.LOGGER.info("[Camafy] {}", line);
        return line;
    }

    /** Rules for a test from JSON in the file's form; {@code null} goes back to the file. */
    public static synchronized void setForTest(@Nullable String json) {
        testJson = json;
        reload();
    }

    static Rules rules() {
        Rules r = rules;
        if (r == null) {
            reload();
            r = rules;
        }
        return r;
    }

    /** The groups in force, in the file's order. */
    public static List<Group> groups() {
        return rules().groups();
    }

    /** The herd {@code type} belongs to by name or tag, or {@code null}; the automatic herd is decided per mob. */
    public static @Nullable Group groupOf(EntityType<?> type) {
        Group g = BY_TYPE.get(type);
        if (g == null) {
            g = find(type);
            BY_TYPE.put(type, g == null ? NONE : g);
        }
        return g == NONE ? null : g;
    }

    /** Whether {@code type} is excluded from every herd. */
    public static boolean excluded(EntityType<?> type) {
        return rules().exclude().contains(BuiltInRegistries.ENTITY_TYPE.getKey(type));
    }

    /** The automatic herd's settings, or {@code null} when it is off. */
    public static @Nullable Group auto() {
        Rules r = rules();
        return r.autoPassive() ? r.auto() : null;
    }

    private static @Nullable Group find(EntityType<?> type) {
        Rules r = rules();
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if (r.exclude().contains(key)) return null;
        for (Group g : r.groups()) {
            for (String e : g.entities()) {
                if (e.startsWith("#")) {
                    ResourceLocation tag = ResourceLocation.tryParse(e.substring(1));
                    if (tag != null && type.is(TagKey.create(Registries.ENTITY_TYPE, tag))) return g;
                } else if (key.toString().equals(e)) {
                    return g;
                }
            }
        }
        return null;
    }

    // ---- reading ------------------------------------------------------------------------------------------------

    private static Rules parse(String json, String source) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject defaults = root.has("defaults") ? root.getAsJsonObject("defaults") : new JsonObject();
        List<Group> groups = new ArrayList<>();
        if (root.has("groups")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("groups").entrySet()) {
                groups.add(group(e.getKey(), e.getValue().getAsJsonObject(), defaults));
            }
        }
        Set<ResourceLocation> exclude = new LinkedHashSet<>();
        if (root.has("exclude")) {
            for (JsonElement e : root.getAsJsonArray("exclude")) {
                ResourceLocation id = ResourceLocation.tryParse(e.getAsString().trim().toLowerCase(Locale.ROOT));
                if (id != null) exclude.add(id);
            }
        }
        boolean autoPassive = !root.has("autoPassive") || root.get("autoPassive").getAsBoolean();
        JsonObject autoJson = root.has("auto") ? root.getAsJsonObject("auto") : new JsonObject();
        Group auto = group("auto", autoJson, defaults);
        return new Rules(List.copyOf(groups), Set.copyOf(exclude), autoPassive, auto, source);
    }

    private static Group group(String id, JsonObject g, JsonObject d) {
        List<String> entities = new ArrayList<>();
        if (g.has("entities")) {
            for (JsonElement e : g.getAsJsonArray("entities")) entities.add(e.getAsString().trim().toLowerCase(Locale.ROOT));
        }
        JsonObject fg = g.has("fightBack") ? g.getAsJsonObject("fightBack") : new JsonObject();
        JsonObject fd = d.has("fightBack") ? d.getAsJsonObject("fightBack") : new JsonObject();
        FightBack fight = new FightBack(
                clamp(num(fg, fd, "chance", 0.0), 0, 1),
                clamp(num(fg, fd, "helperShare", 0.5), 0, 1),
                clamp(num(fg, fd, "defendRadius", 6.0), 0, 32),
                (int) clamp(num(fg, fd, "maxChargers", 2), 0, 16),
                clamp(num(fg, fd, "corneredBonus", 0.2), 0, 1),
                clamp(num(fg, fd, "defendBabyBonus", 0.25), 0, 1),
                (float) clamp(num(fg, fd, "damage", 2.0), 0, 40),
                (float) clamp(num(fg, fd, "knockback", 0.5), 0, 4),
                (int) clamp(num(fg, fd, "hits", 1), 1, 8),
                clamp(num(fg, fd, "chargeSpeed", 1.6), 0.5, 4),
                (int) clamp(num(fg, fd, "chargeTicks", 120), 20, 1200),
                clamp(num(fg, fd, "giveUpDistance", 16.0), 4, 64),
                clamp(num(fg, fd, "babyTaken", 1.0), 0, 1));
        int reactMin = (int) clamp(num(g, d, "reactMinTicks", 0), 0, 200);
        Flight flight = new Flight(
                bool(g, d, "leader", true),
                reactMin,
                (int) Math.max(reactMin, clamp(num(g, d, "reactMaxTicks", 8), 0, 200)),
                clamp(num(g, d, "reactPerBlockTicks", 1.0), 0, 20),
                clamp(num(g, d, "freezeChance", 0.15), 0, 1),
                (int) clamp(num(g, d, "freezeTicks", 20), 0, 200),
                clamp(num(g, d, "panicJitter", 0.3), 0, 0.9),
                clamp(num(g, d, "scatterDegrees", 35), 0, 180),
                clamp(num(g, d, "followWeight", 0.7), 0, 1),
                clamp(num(g, d, "speedJitter", 0.12), 0, 0.5),
                (int) clamp(num(g, d, "commitTicks", 30), 0, 200));
        return new Group(id, List.copyOf(entities),
                clamp(num(g, d, "radius", 16.0), 1, 64),
                clamp(num(g, d, "spreadRadius", 8.0), 1, 32),
                (int) clamp(num(g, d, "spreadDelayTicks", 6), 0, 100),
                (int) clamp(num(g, d, "spreadSteps", 4), 0, 16),
                bool(g, d, "needSight", false),
                (int) clamp(num(g, d, "panicTicks", 120), 20, 1200),
                clamp(num(g, d, "speed", 1.5), 0.5, 4),
                (int) clamp(num(g, d, "propagateCooldownTicks", 40), 0, 1200),
                fight, flight);
    }

    private static double num(JsonObject o, JsonObject d, String key, double fallback) {
        if (o.has(key)) return o.get(key).getAsDouble();
        if (d.has(key)) return d.get(key).getAsDouble();
        return fallback;
    }

    private static boolean bool(JsonObject o, JsonObject d, String key, boolean fallback) {
        if (o.has(key)) return o.get(key).getAsBoolean();
        if (d.has(key)) return d.get(key).getAsBoolean();
        return fallback;
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : lo;
    }

    /** The groups as text (the command and the harness read it). */
    public static String describe() {
        Rules r = rules();
        StringBuilder out = new StringBuilder();
        for (Group g : r.groups()) {
            out.append(g.id()).append(": ").append(String.join(", ", g.entities()))
                    .append(" | radius ").append(g.radius()).append(", panic ").append(g.panicTicks()).append(" ticks, speed ").append(g.speed())
                    .append(", fight back ").append(g.fightBack().chance()).append('\n');
        }
        if (r.autoPassive()) out.append("auto: other mods' passive animals, fight back ").append(r.auto().fightBack().chance()).append('\n');
        if (!r.exclude().isEmpty()) out.append("excluded: ").append(r.exclude()).append('\n');
        return out.toString().trim();
    }

    static final String DEFAULT_FILE = """
            {
              "_help": "Camafy's herds (patches herd_panic and herd_fight_back). A hurt herd animal alarms its herd: they flee away from the attacker, the alarm spreading member to member (spreadRadius, spreadDelayTicks, spreadSteps) up to radius blocks from where it began; needSight asks each one to see the one that alarms it. Babies run after the adults. Leashed, ridden, sitting and named tame animals stay put. With leader on, the herd runs behind a leader (the same adult each time while it lives: the lowest id among the adults in reach) who picks the way away from the attacker where the ground goes on (no cliff, water or wall ahead); the others head roughly where the leader goes, each bent off by up to scatterDegrees and heeding the leader followWeight against its own flight, at the herd's speed give or take speedJitter. Each member waits reactMinTicks to reactMaxTicks plus reactPerBlockTicks per block from the alarm before it bolts (the hurt one at once; a freezeChance of them freezeTicks longer) and runs panicTicks give or take panicJitter; a later alarm makes a running member run on longer, never stop and start over. A member keeps its choice to run or to fight back for at least commitTicks. fightBack: the chance a hurt adult turns on its attacker instead (helperShare of it for adults within defendRadius, at most maxChargers), more when cornered or with a baby near; it charges at chargeSpeed, lands hits blows of damage and knockback, and gives up after chargeTicks or past giveUpDistance. babyTaken (patch herd_baby_carry): the chance each adult within defendRadius turns on a player who picks up a baby of its herd with Carry On (at most maxChargers, in herds whose chance is above 0); the rest of the herd runs. Groups list entity ids and #tags; ids of mods that aren't installed are skipped. Settings a group leaves out come from defaults. autoPassive: other mods' animals with a panic goal of their own and no attack or target goals of their own are herds of their own kind, with the auto settings. Mobs that already fight back on their own are never touched. /herds reload re-reads this file.",
              "defaults": {
                "radius": 16, "spreadRadius": 8, "spreadDelayTicks": 6, "spreadSteps": 4, "needSight": false,
                "panicTicks": 120, "speed": 1.5, "propagateCooldownTicks": 40,
                "leader": true, "reactMinTicks": 0, "reactMaxTicks": 8, "reactPerBlockTicks": 1.0, "freezeChance": 0.15, "freezeTicks": 20,
                "panicJitter": 0.3, "scatterDegrees": 35, "followWeight": 0.7, "speedJitter": 0.12, "commitTicks": 30,
                "fightBack": {
                  "chance": 0.0, "helperShare": 0.5, "defendRadius": 6, "maxChargers": 2,
                  "corneredBonus": 0.2, "defendBabyBonus": 0.25,
                  "damage": 2.0, "knockback": 0.5, "hits": 1, "chargeSpeed": 1.6, "chargeTicks": 120, "giveUpDistance": 16,
                  "babyTaken": 1.0
                }
              },
              "groups": {
                "cattle": {
                  "entities": ["minecraft:cow", "minecraft:mooshroom", "aether:flying_cow", "biomancy:flesh_cow"],
                  "speed": 2.0,
                  "fightBack": { "chance": 0.12, "damage": 3.0, "knockback": 0.8 }
                },
                "horses": {
                  "entities": ["minecraft:horse", "minecraft:donkey", "minecraft:mule"],
                  "speed": 1.6,
                  "fightBack": { "chance": 0.15, "damage": 4.0, "knockback": 1.0 }
                },
                "pigs": {
                  "entities": ["minecraft:pig", "twilightforest:boar", "biomancy:flesh_pig"],
                  "speed": 1.4,
                  "fightBack": { "chance": 0.08, "damage": 2.0, "knockback": 0.3 }
                },
                "sheep": {
                  "entities": ["minecraft:sheep", "twilightforest:bighorn_sheep", "aether:sheepuff", "ad_astra:glacian_ram",
                               "biomancy:flesh_sheep", "biomancy:chroma_sheep", "biomancy:thick_fur_sheep"],
                  "speed": 1.4,
                  "fightBack": { "chance": 0.08, "damage": 2.0, "knockback": 0.6 }
                },
                "deer": {
                  "entities": ["twilightforest:deer"],
                  "speed": 1.8
                },
                "chickens": {
                  "entities": ["minecraft:chicken", "biomancy:flesh_chicken"],
                  "speed": 1.5,
                  "radius": 10
                },
                "rabbits": {
                  "entities": ["minecraft:rabbit", "twilightforest:dwarf_rabbit"],
                  "speed": 2.2,
                  "radius": 10
                }
              },
              "autoPassive": true,
              "auto": { "fightBack": { "chance": 0.0 } },
              "exclude": ["minecraft:llama", "minecraft:trader_llama", "minecraft:goat", "minecraft:polar_bear", "minecraft:bee",
                          "minecraft:wolf", "minecraft:fox", "minecraft:panda", "minecraft:turtle", "minecraft:camel",
                          "minecraft:sniffer", "twilightforest:quest_ram"]
            }
            """;
}
