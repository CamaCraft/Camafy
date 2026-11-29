package net.camacraft.camafy.region;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * A shape in a world's own coordinates (0.1.134): a box between two corners, an upright cylinder, a sphere, or
 * everywhere. It answers {@link #contains}, its {@link #bounds} and a JSON form with a {@code "type"} ({@code box},
 * {@code cylinder}, {@code sphere}, {@code world}); the same four shapes and field names Game Start's regions use
 * ({@code cuboid} is read as {@code box}), so a file of one can be read as the other. Immutable; every number is held
 * finite (a shape read from a file with a number that isn't is refused).
 */
public sealed interface Region permits Region.Box, Region.Cylinder, Region.Sphere, Region.Everywhere {

    boolean contains(double x, double y, double z);

    /** The smallest box round the shape (the world's limits for {@link Everywhere}). */
    AABB bounds();

    /** One line for a staff member: {@code box 10,60,10 to 20,70,20}. */
    String describe();

    JsonObject toJson();

    /** The same shape with its middle at {@code to} (its sizes kept). */
    Region movedTo(Vec3 to);

    /** The same shape round the same middle with {@code radius} (a box: half its width and depth, its heights kept). */
    Region resized(double radius);

    default boolean contains(Vec3 v) {
        return contains(v.x, v.y, v.z);
    }

    default boolean contains(BlockPos p) {
        return contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
    }

    default Vec3 center() {
        return bounds().getCenter();
    }

    /** The point of the shape nearest to {@code p} (itself when it is inside): where a body pushed back in is put. */
    default Vec3 nearestInside(Vec3 p) {
        if (contains(p)) return p;
        AABB b = bounds();
        Vec3 c = new Vec3(clamp(p.x, b.minX, b.maxX), clamp(p.y, b.minY, b.maxY), clamp(p.z, b.minZ, b.maxZ));
        if (contains(c)) return c;
        // a round shape: walk from the clamped point toward the middle until inside
        Vec3 mid = center();
        for (int i = 1; i <= 16; i++) {
            Vec3 q = c.lerp(mid, i / 16.0);
            if (contains(q)) return q;
        }
        return mid;
    }

    // ------------------------------------------------------------------ shapes

    /** A box from {@code min} (inside) to {@code max} (outside), as block corners make it. */
    record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) implements Region {
        public Box {
            double a;
            if (minX > maxX) { a = minX; minX = maxX; maxX = a; }
            if (minY > maxY) { a = minY; minY = maxY; maxY = a; }
            if (minZ > maxZ) { a = minZ; minZ = maxZ; maxZ = a; }
        }

        /** The box holding both blocks whole. */
        public static Box of(BlockPos a, BlockPos b) {
            return new Box(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                    Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
        }

        @Override
        public boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX && y >= minY && y < maxY && z >= minZ && z < maxZ;
        }

        @Override
        public AABB bounds() {
            return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        }

        @Override
        public String describe() {
            return String.format(Locale.ROOT, "box %.0f,%.0f,%.0f to %.0f,%.0f,%.0f", minX, minY, minZ, maxX, maxY, maxZ);
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("type", "box");
            o.addProperty("minX", minX);
            o.addProperty("minY", minY);
            o.addProperty("minZ", minZ);
            o.addProperty("maxX", maxX);
            o.addProperty("maxY", maxY);
            o.addProperty("maxZ", maxZ);
            return o;
        }

        @Override
        public Region movedTo(Vec3 to) {
            double hx = (maxX - minX) / 2, hy = (maxY - minY) / 2, hz = (maxZ - minZ) / 2;
            return new Box(to.x - hx, to.y - hy, to.z - hz, to.x + hx, to.y + hy, to.z + hz);
        }

        @Override
        public Region resized(double radius) {
            double cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2;
            return new Box(cx - radius, minY, cz - radius, cx + radius, maxY, cz + radius);
        }
    }

    /** An upright cylinder round {@code (x, z)} between two heights (infinities for the world's whole height). */
    record Cylinder(double x, double z, double radius, double minY, double maxY) implements Region {
        public Cylinder {
            radius = Math.abs(radius);
            if (minY > maxY) { double a = minY; minY = maxY; maxY = a; }
        }

        @Override
        public boolean contains(double px, double py, double pz) {
            if (py < minY || py > maxY) return false;
            double dx = px - x, dz = pz - z;
            return dx * dx + dz * dz <= radius * radius;
        }

        @Override
        public AABB bounds() {
            return new AABB(x - radius, Math.max(minY, -Limits.Y), z - radius, x + radius, Math.min(maxY, Limits.Y), z + radius);
        }

        public boolean wholeHeight() {
            return minY == Double.NEGATIVE_INFINITY && maxY == Double.POSITIVE_INFINITY;
        }

        @Override
        public String describe() {
            return wholeHeight() ? String.format(Locale.ROOT, "cylinder r %.0f round %.0f,%.0f, every height", radius, x, z)
                    : String.format(Locale.ROOT, "cylinder r %.0f round %.0f,%.0f, y %.0f to %.0f", radius, x, z, minY, maxY);
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("type", "cylinder");
            o.addProperty("cx", x);
            o.addProperty("cz", z);
            o.addProperty("radius", radius);
            if (minY != Double.NEGATIVE_INFINITY) o.addProperty("minY", minY);
            if (maxY != Double.POSITIVE_INFINITY) o.addProperty("maxY", maxY);
            return o;
        }

        @Override
        public Region movedTo(Vec3 to) {
            if (wholeHeight() || Double.isInfinite(minY) || Double.isInfinite(maxY)) return new Cylinder(to.x, to.z, radius, minY, maxY);
            double h = (maxY - minY) / 2;
            return new Cylinder(to.x, to.z, radius, to.y - h, to.y + h);
        }

        @Override
        public Region resized(double r) {
            return new Cylinder(x, z, r, minY, maxY);
        }
    }

    record Sphere(double x, double y, double z, double radius) implements Region {
        public Sphere {
            radius = Math.abs(radius);
        }

        @Override
        public boolean contains(double px, double py, double pz) {
            double dx = px - x, dy = py - y, dz = pz - z;
            return dx * dx + dy * dy + dz * dz <= radius * radius;
        }

        @Override
        public AABB bounds() {
            return new AABB(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius);
        }

        @Override
        public String describe() {
            return String.format(Locale.ROOT, "sphere r %.0f round %.0f,%.0f,%.0f", radius, x, y, z);
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("type", "sphere");
            o.addProperty("cx", x);
            o.addProperty("cy", y);
            o.addProperty("cz", z);
            o.addProperty("radius", radius);
            return o;
        }

        @Override
        public Region movedTo(Vec3 to) {
            return new Sphere(to.x, to.y, to.z, radius);
        }

        @Override
        public Region resized(double r) {
            return new Sphere(x, y, z, r);
        }
    }

    /** The whole world. */
    record Everywhere() implements Region {
        @Override
        public boolean contains(double x, double y, double z) {
            return true;
        }

        @Override
        public AABB bounds() {
            return new AABB(-Limits.XZ, -Limits.Y, -Limits.XZ, Limits.XZ, Limits.Y, Limits.XZ);
        }

        @Override
        public String describe() {
            return "the whole world";
        }

        @Override
        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("type", "world");
            return o;
        }

        @Override
        public Region movedTo(Vec3 to) {
            return this;
        }

        @Override
        public Region resized(double radius) {
            return this;
        }
    }

    /** The world's limits, for bounds. */
    final class Limits {
        public static final double XZ = 3.0E7;
        public static final double Y = 20_000;

        private Limits() {}
    }

    // ------------------------------------------------------------------ JSON

    /**
     * A shape from its JSON form, or null when it is none (an unknown type, a number missing or not finite, a radius
     * of zero). {@code cuboid} is read as {@code box}; a shape without a type is a box.
     */
    @Nullable
    static Region fromJson(@Nullable JsonObject o) {
        if (o == null) return null;
        try {
            String type = o.has("type") ? o.get("type").getAsString().toLowerCase(Locale.ROOT) : "box";
            switch (type) {
                case "box", "cuboid" -> {
                    Box b = new Box(num(o, "minX"), num(o, "minY"), num(o, "minZ"), num(o, "maxX"), num(o, "maxY"), num(o, "maxZ"));
                    return b.maxX > b.minX && b.maxY > b.minY && b.maxZ > b.minZ ? b : null;
                }
                case "cylinder" -> {
                    double minY = o.has("minY") ? num(o, "minY") : Double.NEGATIVE_INFINITY;
                    double maxY = o.has("maxY") ? num(o, "maxY") : Double.POSITIVE_INFINITY;
                    Cylinder c = new Cylinder(num(o, "cx"), num(o, "cz"), num(o, "radius"), minY, maxY);
                    return c.radius > 0 ? c : null;
                }
                case "sphere" -> {
                    Sphere s = new Sphere(num(o, "cx"), num(o, "cy"), num(o, "cz"), num(o, "radius"));
                    return s.radius > 0 ? s : null;
                }
                case "world", "everywhere" -> {
                    return new Everywhere();
                }
                default -> {
                    return null;
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double num(JsonObject o, String key) {
        double v = o.get(key).getAsDouble();
        if (!Double.isFinite(v)) throw new IllegalArgumentException(key + " is not a finite number");
        return v;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
