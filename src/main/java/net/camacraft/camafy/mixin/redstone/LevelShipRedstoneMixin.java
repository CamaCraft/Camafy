package net.camacraft.camafy.mixin.redstone;

import net.camacraft.camafy.compat.locks.LocksRedstone;
import net.camacraft.camafy.compat.vs.ShipRedstone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SignalGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The redstone bridge between Valkyrien Skies ships and the world ({@link ShipRedstone}). Vanilla's three
 * signal questions about one cell, which {@code hasNeighborSignal}, {@code getBestNeighborSignal},
 * {@code hasSignal} and {@code getDirectSignalTo} are built from, are default methods of
 * {@link SignalGetter}. A level answers them here: across a ship's boundary when the cell asked about is an
 * empty cell one side shows of the other, and otherwise exactly as the defaults do (their bodies, Forge's
 * {@code shouldCheckWeakPower} included, are repeated below). Two of the questions built from them,
 * {@code hasNeighborSignal} and {@code getBestNeighborSignal} (how dust, rails and most components read their
 * inputs), are repeated too and also hear a ship block that shares the cell asked about (0.1.22: a ship's
 * redstone block resting on world dust). The bridge's test is one volatile read while no loaded ship carries
 * redstone, and one hash lookup otherwise (server levels only).
 *
 * <p>Overrides rather than injectors: Mixin doesn't inject into an interface's default methods, and a call to
 * {@code SignalGetter.super} doesn't survive being merged into {@code Level}. A mod that hooks the defaults
 * themselves should hook these overrides on {@code Level} too.
 *
 * <p>Priority above the default (0.1.167): Locks Reforged writes {@code hasNeighborSignal} into {@code Level} as well, and
 * of two mixins of one priority Mixin keeps the method of the one applied first and skips the other's with a line in the log.
 * That was Camafy's in a client and Locks' on a dedicated server, where a ship's redstone block sharing a cell with a
 * rail, a lamp or a door then powered nothing. This one asks Locks' question first, so it is the one to keep.
 */
@Mixin(value = Level.class, priority = 1100)
public abstract class LevelShipRedstoneMixin implements SignalGetter {
    @Override
    public int getSignal(BlockPos pos, Direction direction) {
        int bridged = ShipRedstone.bridged(this, pos, direction, ShipRedstone.SIGNAL);
        if (bridged >= 0) return bridged;
        BlockState state = this.getBlockState(pos);
        int signal = state.getSignal(this, pos, direction);
        return state.shouldCheckWeakPower(this, pos, direction) ? Math.max(signal, this.getDirectSignalTo(pos)) : signal;
    }

    @Override
    public int getDirectSignal(BlockPos pos, Direction direction) {
        int bridged = ShipRedstone.bridged(this, pos, direction, ShipRedstone.DIRECT);
        if (bridged >= 0) return bridged;
        return this.getBlockState(pos).getDirectSignal(this, pos, direction);
    }

    @Override
    public int getControlInputSignal(BlockPos pos, Direction direction, boolean diodesOnly) {
        int bridged = ShipRedstone.bridged(this, pos, direction, diodesOnly ? ShipRedstone.CONTROL_DIODES : ShipRedstone.CONTROL);
        if (bridged >= 0) return bridged;
        BlockState state = this.getBlockState(pos);
        if (diodesOnly) return DiodeBlock.isDiode(state) ? this.getDirectSignal(pos, direction) : 0;
        if (state.is(Blocks.REDSTONE_BLOCK)) return 15;
        if (state.is(Blocks.REDSTONE_WIRE)) return state.getValue(RedStoneWireBlock.POWER);
        return state.isSignalSource() ? this.getDirectSignal(pos, direction) : 0;
    }

    /**
     * Vanilla's six neighbours, then a ship block sharing the cell itself ({@link ShipRedstone#sameCellSignal}:
     * a ship's redstone block resting on a world rail powers it). The same-cell test is one volatile read while
     * no loaded ship carries redstone. A block Locks Reforged has locked hears nothing ({@link LocksRedstone}):
     * Locks adds this same method to {@code Level} for that, and Mixin keeps only this one.
     */
    @Override
    public boolean hasNeighborSignal(BlockPos pos) {
        if (LocksRedstone.locked((Level) (Object) this, pos)) return false;
        if (this.getSignal(pos.below(), Direction.DOWN) > 0) return true;
        if (this.getSignal(pos.above(), Direction.UP) > 0) return true;
        if (this.getSignal(pos.north(), Direction.NORTH) > 0) return true;
        if (this.getSignal(pos.south(), Direction.SOUTH) > 0) return true;
        if (this.getSignal(pos.west(), Direction.WEST) > 0) return true;
        if (this.getSignal(pos.east(), Direction.EAST) > 0) return true;
        return ShipRedstone.sameCellSignal((Level) (Object) this, pos) > 0;
    }

    /** Vanilla's best of the six neighbours, then a ship block sharing the cell (dust under a ship's redstone block). */
    @Override
    public int getBestNeighborSignal(BlockPos pos) {
        int best = 0;
        for (Direction direction : SignalGetter.DIRECTIONS) {
            int signal = this.getSignal(pos.relative(direction), direction);
            if (signal >= 15) return 15;
            if (signal > best) best = signal;
        }
        return Math.max(best, ShipRedstone.sameCellSignal((Level) (Object) this, pos));
    }
}
