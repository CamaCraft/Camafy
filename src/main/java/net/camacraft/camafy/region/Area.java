package net.camacraft.camafy.region;

import com.google.gson.JsonObject;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.field.Field;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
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
 *
 * <p><b>An area on a ship</b> (0.1.143, {@link #onShip}): an area may belong to a Valkyrien Skies ship ({@link #ship()},
 * by id), its shape then in the ship's own (shipyard) coordinates, so it goes wherever the ship goes. A place is judged
 * in the ship's frame: a shipyard position (the ship's blocks, a player seated on it) as it is, a world position (a
 * player standing on the deck: Valkyrien Skies keeps those in world space) taken into the ship's space through its
 * current pose. While the ship isn't loaded, or is gone, the area holds nothing. {@link #ofShip} makes one round a
 * ship's blocks with room over its deck.
 * <pre>{@code
 * Area spawn = new Area("spawn", level.dimension().location().toString(), new Region.Cylinder(0, 0, 48, -64, 320), 0);
 * if (spawn.contains(player)) ...
 * JsonObject saved = spawn.toJson();          // {"name": "spawn", "dimension": "...", "priority": 0, "shape": {...}}
 * Area again = Area.fromJson(saved);
 * }</pre>
 */
public record Area(String name, String dimension, Region shape, int priority, long ship) {
    public Area {
        name = name == null ? "" : name;
        dimension = dimension == null || dimension.isBlank() ? "minecraft:overworld" : dimension.trim().toLowerCase(Locale.ROOT);
        if (shape == null) throw new IllegalArgumentException("an area needs a shape");
    }

    /** An area of the world itself (no ship). */
    public Area(String name, String dimension, Region shape, int priority) {
        this(name, dimension, shape, priority, ShipRef.NO_ID);
    }

    /** Whether the area belongs to a ship (its shape in the ship's own coordinates). @since 0.1.143 */
    public boolean onShip() {
        return ship != ShipRef.NO_ID;
    }

    /** Whether the world position {@code pos} of {@code level} lies in the area (a shipyard position: where its ship is). */
    public boolean contains(Level level, Vec3 pos) {
        if (!dimension.equals(level.dimension().location().toString())) return false;
        if (onShip()) return shape.contains(shipPosition(level, pos));
        return shape.contains(worldPosition(level, pos));
    }

    /**
     * {@code pos} in this ship area's own coordinates: a shipyard position as it is, a world position through the ship's
     * current pose; a position far outside every shape while the ship isn't loaded. Only for an area {@link #onShip}.
     * @since 0.1.143
     */
    public Vec3 shipPosition(Level level, Vec3 pos) {
        try {
            if (Ships.inShipyard(level, pos.x, pos.y, pos.z)) return pos;
            ShipRef ref = Ships.byId(level, ship);
            Vec3 local = ref == null ? null : ref.toShip(pos);
            return local == null ? NOWHERE : local;
        } catch (RuntimeException | LinkageError e) {
            return NOWHERE;
        }
    }

    /** No shape holds it (beyond the world's and the shipyard's limits). */
    private static final Vec3 NOWHERE = new Vec3(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE);

    /** The area's ship in {@code level}, or null when it has none or the ship isn't loaded there. @since 0.1.143 */
    @Nullable
    public ShipRef shipIn(Level level) {
        if (!onShip() || !dimension.equals(level.dimension().location().toString())) return null;
        try {
            return Ships.byId(level, ship);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /**
     * An area round a ship's blocks as they are now: their box widened by {@code around} on every side and raised by
     * {@code above} over the top (the deck's air, where players stand), in the ship's own coordinates. Null when the
     * ship can't be found or has no blocks. @since 0.1.143
     */
    @Nullable
    public static Area ofShip(String name, ShipRef ship, int above, int around, int priority) {
        Region box = shipBox(ship, above, around);
        return box == null ? null : new Area(name, ship.dimension().location().toString(), box, priority, ship.id());
    }

    /** The box of {@link #ofShip}: the ship's blocks (inclusive) widened and raised, or null. @since 0.1.143 */
    @Nullable
    public static Region.Box shipBox(ShipRef ship, int above, int around) {
        BoundingBox b = ship == null ? null : ship.shipyardBlocks();
        if (b == null) return null;
        int a = Math.max(0, around), up = Math.max(0, above);
        return new Region.Box(b.minX() - a, b.minY() - a, b.minZ() - a, b.maxX() + 1 + a, b.maxY() + 1 + Math.max(a, up), b.maxZ() + 1 + a);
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
        return new Area(name, dimension, shape, priority, ship);
    }

    public Area withPriority(int priority) {
        return new Area(name, dimension, shape, priority, ship);
    }

    public String describe() {
        return name + ": " + shape.describe() + (onShip() ? " on ship " + ship : "") + " in " + dimension + (priority != 0 ? ", priority " + priority : "");
    }

    /**
     * The area as a {@link Field} to show players (its outline on the ground and its heights): a circle for a cylinder
     * or a sphere, a box for a box; null for the whole world, which has no edge, and for an area on a ship.
     */
    @Nullable
    public Field toField(String id) {
        ResourceKey<Level> key = key();
        if (key == null || onShip()) return null; // a field stands in the world; a ship's area moves with the ship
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
        if (onShip()) o.addProperty("ship", ship);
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
            long ship = o.has("ship") ? o.get("ship").getAsLong() : ShipRef.NO_ID;
            return new Area(name, dimension, shape, priority, ship);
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
            if (a.onShip()) {
                if (a.contains(level, pos)) best = a;
                continue;
            }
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
