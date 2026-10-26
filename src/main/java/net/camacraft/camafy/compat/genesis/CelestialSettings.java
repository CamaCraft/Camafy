package net.camacraft.camafy.compat.genesis;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Camafy's own settings for VS Genesis bodies, by body id, kept in {@code <world>/camafy/celestials.json} and synced to
 * every client: how strongly and how far a body pulls in space, how far a star's heat reaches, and how a planet without a
 * picture of its own looks (Earth's or the moon's picture, tinted). Anything not set takes the default for the body's
 * kind. Written by the {@code /planet} commands; editable by hand while the server is stopped.
 *
 * @since 0.1.50
 */
public final class CelestialSettings {
    /** Reach of a body's pull, in its radii from the centre, when nothing sets it: planets and moons far, stars only close. */
    public static final double DEFAULT_BODY_GRAVITY_RANGE = 16.0;
    public static final double DEFAULT_STAR_GRAVITY_RANGE = 3.0;
    public static final double DEFAULT_BLACK_HOLE_GRAVITY_RANGE = 8.0;
    /** Reach of a star's heat, in its radii from the centre. */
    public static final double DEFAULT_STAR_HEAT_RANGE = 2.5;

    /**
     * One body's settings; NaN, -1 and null mean "the default for its kind".
     *
     * @param gravityScale multiplies Genesis' own gravity value (1: as Genesis says; 0: no pull)
     * @param gravityRange how far the pull reaches, in radii from the centre
     * @param heatRange    how far a star's heat reaches, in radii from the centre (0 for no heat)
     * @param tint         0xRRGGBB the picture is multiplied by, or -1
     * @param look         "earth" or "moon": the picture a body without its own is drawn with, or null (Camafy decides)
     */
    public record Entry(double gravityScale, double gravityRange, double heatRange, int tint, @Nullable String look) {
        public static final Entry DEFAULT = new Entry(1.0, Double.NaN, Double.NaN, -1, null);

        /** The pull's reach in radii for a body of this kind. */
        public double gravityRangeFor(Celestials.Kind kind) {
            if (!Double.isNaN(gravityRange)) return gravityRange;
            return switch (kind) {
                case STAR -> DEFAULT_STAR_GRAVITY_RANGE;
                case BLACK_HOLE -> DEFAULT_BLACK_HOLE_GRAVITY_RANGE;
                default -> DEFAULT_BODY_GRAVITY_RANGE;
            };
        }

        /** The heat's reach in radii for a body of this kind (only stars are hot by default). */
        public double heatRangeFor(Celestials.Kind kind) {
            if (!Double.isNaN(heatRange)) return heatRange;
            return kind == Celestials.Kind.STAR ? DEFAULT_STAR_HEAT_RANGE : 0.0;
        }

        Entry withGravity(double scale, double range) {
            return new Entry(scale, range, heatRange, tint, look);
        }

        Entry withHeat(double range) {
            return new Entry(gravityScale, gravityRange, range, tint, look);
        }

        Entry withLook(int rgb, @Nullable String base) {
            return new Entry(gravityScale, gravityRange, heatRange, rgb, base);
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<ResourceLocation, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static volatile @Nullable Path file;
    /** Bumped on every change, so a client cache keyed by it (the tinted pictures) knows to look again. */
    private static volatile int revision;

    private CelestialSettings() {
    }

    /** A body's settings (the defaults when nothing is set). */
    public static Entry of(ResourceLocation body) {
        return ENTRIES.getOrDefault(body, Entry.DEFAULT);
    }

    public static int revision() {
        return revision;
    }

    /** Every body with settings of its own. */
    public static Map<ResourceLocation, Entry> all() {
        return Map.copyOf(ENTRIES);
    }

    // ---- server ---------------------------------------------------------------------------------------------------

    static void load(MinecraftServer server) {
        ENTRIES.clear();
        Path path = server.getWorldPath(LevelResource.ROOT).resolve("camafy").resolve("celestials.json");
        file = path;
        if (Files.exists(path)) {
            try {
                readInto(JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException | RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] {} doesn't read; Genesis bodies keep their defaults", path, e);
            }
        }
        revision++;
    }

    static void unload() {
        ENTRIES.clear();
        file = null;
        revision++;
    }

    static void set(ResourceLocation body, Entry entry) {
        if (entry.equals(Entry.DEFAULT)) ENTRIES.remove(body);
        else ENTRIES.put(body, entry);
        revision++;
        save();
    }

    private static void save() {
        Path path = file;
        if (path == null) return;
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(toJson()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't save {}", path, e);
        }
    }

    // ---- JSON (the file and the client sync) ---------------------------------------------------------------------

    static JsonObject toJson() {
        JsonObject bodies = new JsonObject();
        ENTRIES.forEach((id, e) -> {
            JsonObject o = new JsonObject();
            if (e.gravityScale() != 1.0) o.addProperty("gravityScale", e.gravityScale());
            if (!Double.isNaN(e.gravityRange())) o.addProperty("gravityRange", e.gravityRange());
            if (!Double.isNaN(e.heatRange())) o.addProperty("heatRange", e.heatRange());
            if (e.tint() >= 0) o.addProperty("tint", String.format(java.util.Locale.ROOT, "#%06x", e.tint()));
            if (e.look() != null) o.addProperty("look", e.look());
            bodies.add(id.toString(), o);
        });
        JsonObject root = new JsonObject();
        root.addProperty("_comment", "Camafy's settings for VS Genesis bodies (see the /planet command). gravityScale multiplies the body's own "
                + "gravity; gravityRange and heatRange are in the body's radii from its centre; tint is #rrggbb; look is earth or moon.");
        root.add("bodies", bodies);
        return root;
    }

    static void readInto(JsonObject root) {
        JsonObject bodies = root.has("bodies") ? root.getAsJsonObject("bodies") : new JsonObject();
        for (String key : bodies.keySet()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id == null || !bodies.get(key).isJsonObject()) continue;
            JsonObject o = bodies.getAsJsonObject(key);
            double scale = o.has("gravityScale") ? o.get("gravityScale").getAsDouble() : 1.0;
            double range = o.has("gravityRange") ? o.get("gravityRange").getAsDouble() : Double.NaN;
            double heat = o.has("heatRange") ? o.get("heatRange").getAsDouble() : Double.NaN;
            int tint = -1;
            if (o.has("tint")) {
                String t = o.get("tint").getAsString().replace("#", "");
                try {
                    tint = Integer.parseInt(t, 16) & 0xFFFFFF;
                } catch (NumberFormatException ignored) {
                    tint = -1;
                }
            }
            String look = o.has("look") ? o.get("look").getAsString() : null;
            ENTRIES.put(id, new Entry(scale, range, heat, tint, look));
        }
    }

    /**
     * A client's copy, from the server's sync. On an integrated server the client shares this map with the server, which
     * is the one writing it: a packet read later than the change after it put the older settings back (a tint set right
     * after {@code /planet moon} came out as the kind's), so there the client only notes that something changed.
     */
    static void receive(String json) {
        if (net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer() != null) {
            revision++;
            return;
        }
        ENTRIES.clear();
        try {
            readInto(JsonParser.parseString(json).getAsJsonObject());
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] the server's Genesis body settings don't read", e);
        }
        revision++;
    }
}
