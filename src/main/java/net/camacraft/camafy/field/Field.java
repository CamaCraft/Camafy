package net.camacraft.camafy.field;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * One field as a server shows it and a client draws it: an area of a world (a circle, or a box whose square is the
 * common case) from one height to another or over the world's whole height, drawn in a style and a colour, with a
 * soft tint on the screen of a player whose camera is outside it (or inside it, {@link #tintInside}), and a move: from
 * {@link #shape} to a target shape between two game times, which every client works out on its own, frame by frame,
 * so a shrinking zone costs one message per change and none per tick.
 *
 * <p>A field has no effect on the world: nothing collides with it and nothing is hurt by it; what happens to a player
 * outside it is the host's business ({@link #contains} answers where it is at a time).
 *
 * <p>Immutable; the {@code with...} methods make changed copies. Colours are ARGB: the colour's alpha is the wall's
 * strength (255 full). Coordinates are block coordinates of the field's own world.
 *
 * @param id            the field's name, unique per player ({@code modid:name} by custom); showing a field of the same
 *                      id again replaces it on the client
 * @param dimension     the world it is in ({@code minecraft:overworld}); a client draws only the fields of the world it
 *                      is in
 * @param shape         where it is (before its move starts, when it has one)
 * @param minY          its lowest height, or {@link Double#NEGATIVE_INFINITY} for the world's bottom
 * @param maxY          its highest height, or {@link Double#POSITIVE_INFINITY} for the world's top
 * @param color         the wall's colour and strength
 * @param tintColor     the screen tint's colour (its alpha is not used)
 * @param tintStrength  how strong the tint is, 0 (none) to 1
 * @param tintInside    false: the tint shows while the camera is outside the field (a safe zone); true: while it is
 *                      inside (a danger area)
 * @param style         how it is drawn
 * @param move          where it is going and when, or null for a field that stands still
 * @since 0.1.100
 */
public record Field(String id, String dimension, Shape shape, double minY, double maxY, int color, int tintColor,
                    float tintStrength, boolean tintInside, Style style, @Nullable Move move) {

    /** The colour a field has unless it is given one: a strong purple. */
    public static final int DEFAULT_COLOR = 0xFFA850FF;
    /** Ids are cut to this length on the wire. */
    public static final int MAX_ID = 64;
    /** Coordinates are held inside the world's limits (a little beyond 30 million). */
    public static final double MAX_COORD = 3.0E7;

    public Field {
        id = id == null ? "" : id.length() <= MAX_ID ? id : id.substring(0, MAX_ID);
        dimension = dimension == null || dimension.isBlank() ? "minecraft:overworld" : dimension;
        if (shape == null) shape = Shape.circle(0, 0, 0);
        if (Double.isNaN(minY)) minY = Double.NEGATIVE_INFINITY;
        if (Double.isNaN(maxY)) maxY = Double.POSITIVE_INFINITY;
        if (minY > maxY) {
            double t = minY;
            minY = maxY;
            maxY = t;
        }
        tintStrength = Float.isFinite(tintStrength) ? Math.max(0.0F, Math.min(1.0F, tintStrength)) : 0.0F;
        if (style == null) style = Style.ENERGY_WALL;
    }

    // ------------------------------------------------------------------ making one

    /** A circle over the world's whole height, in the default colour, without a tint. */
    public static Field circle(String id, ResourceKey<Level> dimension, double x, double z, double radius) {
        return of(id, dimension, Shape.circle(x, z, radius));
    }

    /** A square (a box with sides of {@code 2 * half}) over the world's whole height. */
    public static Field square(String id, ResourceKey<Level> dimension, double x, double z, double half) {
        return of(id, dimension, Shape.square(x, z, half));
    }

    /** A box between two corners over the world's whole height (add {@link #withHeights} for a box of heights). */
    public static Field box(String id, ResourceKey<Level> dimension, double x1, double z1, double x2, double z2) {
        return of(id, dimension, Shape.box(x1, z1, x2, z2));
    }

    public static Field of(String id, ResourceKey<Level> dimension, Shape shape) {
        return new Field(id, dimension.location().toString(), shape, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY,
                DEFAULT_COLOR, DEFAULT_COLOR, 0.0F, false, Style.ENERGY_WALL, null);
    }

    public Field withShape(Shape shape) {
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, tintInside, style, move);
    }

    /** From {@code minY} to {@code maxY}; infinities for the world's bottom or top. */
    public Field withHeights(double minY, double maxY) {
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, tintInside, style, move);
    }

    public Field withColor(int argb) {
        return new Field(id, dimension, shape, minY, maxY, argb, tintColor, tintStrength, tintInside, style, move);
    }

    /** A tint of {@code rgb} at {@code strength} (0 to 1) while the camera is outside the field. */
    public Field withTint(int rgb, float strength) {
        return new Field(id, dimension, shape, minY, maxY, color, rgb, strength, false, style, move);
    }

    /** A tint while the camera is inside the field (a danger area) rather than outside it. */
    public Field withTintInside(boolean inside) {
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, inside, style, move);
    }

    public Field withStyle(Style style) {
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, tintInside, style, move);
    }

    public Field withMove(@Nullable Move move) {
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, tintInside, style, move);
    }

    public Field withId(String id) {
        return new Field(id, dimension, shape, minY, maxY, color, tintColor, tintStrength, tintInside, style, move);
    }

    /**
     * This field moving from where it is at {@code now} to {@code to}: after {@code waitTicks}, over {@code ticks}.
     * With no wait and no time it is simply put there. Game times are the field's world's ({@code Level.getGameTime}).
     */
    public Field movedTo(Shape to, long now, int waitTicks, int ticks) {
        Shape from = shapeAt(now);
        if (waitTicks <= 0 && ticks <= 0) return withShape(to).withMove(null);
        return withShape(from).withMove(new Move(to, now + Math.max(0, waitTicks), Math.max(0, ticks)));
    }

    /** The same field standing still where it is at {@code now}. */
    public Field stoppedAt(long now) {
        return withShape(shapeAt(now)).withMove(null);
    }

    // ------------------------------------------------------------------ where it is

    /** Where the field is at a game time of its world (a fraction of a tick allowed). */
    public Shape shapeAt(double gameTime) {
        Move m = move;
        if (m == null) return shape;
        if (gameTime <= m.startTick()) return shape;
        if (m.ticks() <= 0 || gameTime >= m.startTick() + m.ticks()) return m.to();
        return shape.lerp(m.to(), (gameTime - m.startTick()) / m.ticks());
    }

    /** Whether a point is inside the field at a game time (the heights included). */
    public boolean contains(double x, double y, double z, double gameTime) {
        return y >= minY && y <= maxY && shapeAt(gameTime).contains(x, z);
    }

    /** Whether the field spans the world's whole height. */
    public boolean wholeHeight() {
        return minY == Double.NEGATIVE_INFINITY && maxY == Double.POSITIVE_INFINITY;
    }

    /** The game time its move ends, or {@link Long#MIN_VALUE} for one that stands still. */
    public long settlesAt() {
        return move == null ? Long.MIN_VALUE : move.startTick() + move.ticks();
    }

    // ------------------------------------------------------------------ parts

    /**
     * A field's outline on the ground: its middle and its half sizes. A circle's radius is {@link #halfX}; a box has a
     * half size along each axis (a square has two equal ones).
     */
    public record Shape(Kind kind, double x, double z, double halfX, double halfZ) {
        public Shape {
            if (kind == null) kind = Kind.CIRCLE;
            x = clampCoord(x);
            z = clampCoord(z);
            halfX = clampHalf(halfX);
            halfZ = kind == Kind.CIRCLE ? halfX : clampHalf(halfZ);
        }

        public static Shape circle(double x, double z, double radius) {
            return new Shape(Kind.CIRCLE, x, z, radius, radius);
        }

        public static Shape square(double x, double z, double half) {
            return new Shape(Kind.BOX, x, z, half, half);
        }

        public static Shape box(double x1, double z1, double x2, double z2) {
            return new Shape(Kind.BOX, (x1 + x2) / 2, (z1 + z2) / 2, Math.abs(x2 - x1) / 2, Math.abs(z2 - z1) / 2);
        }

        public double radius() {
            return halfX;
        }

        public double minX() { return x - halfX; }
        public double maxX() { return x + halfX; }
        public double minZ() { return z - halfZ; }
        public double maxZ() { return z + halfZ; }

        public boolean contains(double px, double pz) {
            double dx = px - x, dz = pz - z;
            return kind == Kind.CIRCLE ? dx * dx + dz * dz <= halfX * halfX : Math.abs(dx) <= halfX && Math.abs(dz) <= halfZ;
        }

        /** How far a point is from the outline, inside or out (always positive). */
        public double edgeDistance(double px, double pz) {
            double dx = px - x, dz = pz - z;
            if (kind == Kind.CIRCLE) return Math.abs(Math.sqrt(dx * dx + dz * dz) - halfX);
            double ox = Math.abs(dx) - halfX, oz = Math.abs(dz) - halfZ;
            if (ox <= 0 && oz <= 0) return Math.min(-ox, -oz);
            double cx = Math.max(ox, 0), cz = Math.max(oz, 0);
            return Math.sqrt(cx * cx + cz * cz);
        }

        /**
         * The shape a fraction {@code t} of the way to {@code to}: the middle and the sizes move in a straight line. A
         * move between a circle and a box keeps this shape's kind until it arrives.
         */
        public Shape lerp(Shape to, double t) {
            if (t <= 0) return this;
            if (t >= 1) return to;
            return new Shape(kind, x + (to.x - x) * t, z + (to.z - z) * t, halfX + (to.halfX - halfX) * t,
                    halfZ + (to.halfZ - halfZ) * t);
        }

        private static double clampCoord(double v) {
            return Double.isFinite(v) ? Math.max(-MAX_COORD, Math.min(MAX_COORD, v)) : 0.0;
        }

        private static double clampHalf(double v) {
            return Double.isFinite(v) ? Math.max(0.0, Math.min(MAX_COORD, v)) : 0.0;
        }
    }

    public enum Kind { CIRCLE, BOX }

    /**
     * A field's way from {@link Field#shape} to {@code to}: it starts at the game time {@code startTick} (it may lie in
     * the past or the future) and takes {@code ticks}.
     */
    public record Move(Shape to, long startTick, int ticks) {
        public Move {
            if (to == null) to = Shape.circle(0, 0, 0);
            ticks = Math.max(0, ticks);
        }
    }

    /**
     * How a field is drawn. Only one so far; a client that meets a style it does not know (a newer server) draws the
     * energy wall.
     */
    public enum Style {
        /**
         * An animated translucent wall of soft diagonal stripes that drift, like the world border's, in the field's
         * colour over a faint sheet of it: the stripes clear near the camera and gone with distance, so a far wall is
         * a soft band of colour.
         */
        ENERGY_WALL("energy_wall");

        private final String id;

        Style(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Style of(@Nullable String id) {
            if (id != null) {
                String key = id.trim().toLowerCase(Locale.ROOT);
                for (Style s : values()) if (s.id.equals(key) || s.name().toLowerCase(Locale.ROOT).equals(key)) return s;
            }
            return ENERGY_WALL;
        }
    }
}
