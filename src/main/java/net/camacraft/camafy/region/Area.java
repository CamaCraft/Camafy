package net.camacraft.camafy.region;

import com.google.gson.JsonObject;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.field.Field;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Locale;

/**
 * A named {@link Region} of one world with a priority (0.1.134): what a mod keeps for a safe area, a jail, a market or
 * a game's zone. A place is judged in world space: a position in Valkyrien Skies' shipyard (a block of a ship, a player
 * seated on one) is taken to where its ship is first ({@code Ships.toWorld}), so a ship parked in an area is in it and
 * the shipyard itself is in none. Where areas overlap, {@link #highest} picks the one with the highest priority (the
 * first of equals).
 * <pre>{@code
 * Area spawn = new Area("spawn", level.dimension().location().toString(), new Region.Cylinder(0, 0, 48, -64, 320), 0);
 * if (spawn.contains(player)) ...
 * JsonObject saved = spawn.toJson();          // {"name": "spawn", "dimension": "...", "priority": 0, "shape": {...}}
 * Area again = Area.fromJson(saved);
 * }</pre>
 */
public record Area(String name, String dimension, Region shape, int priority) {
    public Area {
        name = name == null ? "" : name;
        dimension = dimension == null || dimension.isBlank() ? "minecraft:overworld" : dimension.trim().toLowerCase(Locale.ROOT);
        if (shape == null) throw new IllegalArgumentException("an area needs a shape");
    }

    /** Whether the world position {@code pos} of {@code level} lies in the area (a shipyard position: where its ship is). */
    public boolean contains(Level level, Vec3 pos) {
        if (!dimension.equals(level.dimension().location().toString())) return false;
        return shape.contains(worldPosition(level, pos));
    }

    public boolean contains(Entity entity) {
        return contains(entity.level(), entity.position());
    }

    /** A plain check of world coordinates that are known not to be a shipyard's. */
    public boolean containsWorld(String dimensionId, double x, double y, double z) {
        return dimension.equals(dimensionId) && shape.contains(x, y, z);
    }

    @Nullable
    public ResourceKey<Level> key() {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        return id == null ? null : ResourceKey.create(Registries.DIMENSION, id);
    }

    /** The area's world on this server, or null while it isn't loaded. */
    @Nullable
    public ServerLevel level(MinecraftServer server) {
        ResourceKey<Level> key = key();
        return key == null ? null : server.getLevel(key);
    }

    public Area withShape(Region shape) {
        return new Area(name, dimension, shape, priority);
    }

    public Area withPriority(int priority) {
        return new Area(name, dimension, shape, priority);
    }

    public String describe() {
        return name + ": " + shape.describe() + " in " + dimension + (priority != 0 ? ", priority " + priority : "");
    }

    /**
     * The area as a {@link Field} to show players (its outline on the ground and its heights): a circle for a cylinder
     * or a sphere, a box for a box; null for the whole world, which has no edge.
     */
    @Nullable
    public Field toField(String id) {
        ResourceKey<Level> key = key();
        if (key == null) return null;
        if (shape instanceof Region.Box b) {
            return Field.box(id, key, b.minX(), b.minZ(), b.maxX(), b.maxZ()).withHeights(b.minY(), b.maxY());
        }
        if (shape instanceof Region.Cylinder c) {
            return Field.circle(id, key, c.x(), c.z(), c.radius()).withHeights(c.minY(), c.maxY());
        }
        if (shape instanceof Region.Sphere s) {
            return Field.circle(id, key, s.x(), s.z(), s.radius()).withHeights(s.y() - s.radius(), s.y() + s.radius());
        }
        return null;
    }

    // ------------------------------------------------------------------ JSON

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("dimension", dimension);
        if (priority != 0) o.addProperty("priority", priority);
        o.add("shape", shape.toJson());
        return o;
    }

    /** An area from its JSON form, or null when its shape is none. */
    @Nullable
    public static Area fromJson(@Nullable JsonObject o) {
        if (o == null) return null;
        try {
            Region shape = Region.fromJson(o.has("shape") && o.get("shape").isJsonObject() ? o.getAsJsonObject("shape") : null);
            if (shape == null) return null;
            String name = o.has("name") ? o.get("name").getAsString() : "";
            String dimension = o.has("dimension") ? o.get("dimension").getAsString() : "minecraft:overworld";
            int priority = o.has("priority") ? o.get("priority").getAsInt() : 0;
            return new Area(name, dimension, shape, priority);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ several areas

    /** The area of {@code areas} holding the place with the highest priority (the first of equals), or null. */
    @Nullable
    public static Area highest(Collection<Area> areas, Level level, Vec3 pos) {
        String dim = level.dimension().location().toString();
        Vec3 world = null;
        Area best = null;
        for (Area a : areas) {
            if (!a.dimension.equals(dim) || (best != null && a.priority <= best.priority)) continue;
            if (world == null) world = worldPosition(level, pos);
            if (a.shape.contains(world)) best = a;
        }
        return best;
    }

    /** {@code pos} in world space: a shipyard position through its loaded ship, anything else as it is. */
    public static Vec3 worldPosition(Level level, Vec3 pos) {
        try {
            return Ships.toWorld(level, pos);
        } catch (RuntimeException | LinkageError e) {
            return pos;
        }
    }
}
