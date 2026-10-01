package net.camacraft.camafy.liquid;

import net.camacraft.camafy.compat.gravity.Gravity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;

/**
 * Which way liquids fall. {@link Direction#DOWN} in a plain world; inside a gravity mod's field
 * (Gravity Unbound's plating, through {@link Gravity#cardinalDownAt}) the field's own down, so a
 * liquid pours sideways in a sideways field and pools on the ceiling in an inverted one. A liquid
 * that treats down as up ({@link LiquidProperties#antiGravity()}) gets the opposite.
 *
 * <p>Cheap: one provider call per query, no allocation. Safe on both sides; a {@link BlockGetter}
 * that isn't a {@link Level} (a chunk being generated, a structure template) answers DOWN.
 *
 * @since 0.1.17
 */
public final class LiquidGravity {
    private LiquidGravity() {}

    /** The world's local down at a position: the gravity provider's cardinal, else DOWN. */
    public static Direction downAt(BlockGetter level, BlockPos pos) {
        if (level instanceof Level real) return Gravity.cardinalDownAt(real, pos);
        return Direction.DOWN;
    }

    /** The down a particular liquid falls along at a position: the local down, flipped for an anti-gravity liquid. */
    public static Direction downAt(BlockGetter level, BlockPos pos, LiquidProperties liquid) {
        Direction down = downAt(level, pos);
        return liquid != null && liquid.antiGravity() ? down.getOpposite() : down;
    }

    /**
     * How strongly gravity pulls at a position, as a multiple of vanilla's ({@link Gravity#strengthAt}):
     * a liquid's fall is scaled by this times its {@link LiquidProperties#gravityResponse()}. 1 for a
     * {@link BlockGetter} that isn't a {@link Level}.
     */
    public static double strengthAt(BlockGetter level, BlockPos pos) {
        if (level instanceof Level real) return Gravity.strengthAt(real, pos);
        return 1.0;
    }

    /**
     * The pull a liquid feels at a position: the field's strength times the liquid's gravity
     * response. 0 for a liquid with no response at all (it never follows a field).
     */
    public static double pullAt(BlockGetter level, BlockPos pos, LiquidProperties liquid) {
        double response = liquid == null ? 1.0 : liquid.gravityResponse();
        return response <= 0.0 ? 0.0 : response * strengthAt(level, pos);
    }

    /** The four directions perpendicular to a down: what "sideways" means for a liquid falling that way. */
    public static Direction[] sidesOf(Direction down) {
        return switch (down.getAxis()) {
            case Y -> SIDES_Y;
            case X -> SIDES_X;
            case Z -> SIDES_Z;
        };
    }

    private static final Direction[] SIDES_Y = { Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };
    private static final Direction[] SIDES_X = { Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH };
    private static final Direction[] SIDES_Z = { Direction.UP, Direction.DOWN, Direction.WEST, Direction.EAST };
}
