package net.camacraft.camafy.weight;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.Function;

/**
 * Outside knowledge the weight model can use without depending on the mod that has it. The
 * weight package must not touch Valkyrien Skies (it is optional, see {@code checkIsolation}), so
 * VS's block masses arrive through here: Camafy's VS support plugs its lookup in at startup, and
 * without VS block items simply fall back to {@code defaultItemWeightKg}.
 */
public final class WeightSources {
    private static final Function<BlockState, OptionalDouble> NONE = state -> OptionalDouble.empty();

    private static volatile Function<BlockState, OptionalDouble> blockMass = NONE;

    private WeightSources() {}

    /**
     * Where block masses (kg for one full block) come from, e.g. {@code Ships::blockMassKg}.
     * Return empty for a block the source knows nothing about. Replaces any earlier source and
     * drops cached entity weights so inventories are re-priced.
     */
    public static void setBlockMassSource(Function<BlockState, OptionalDouble> source) {
        blockMass = Objects.requireNonNull(source, "source");
        LogOnce.reset("camafy-weight-block-mass");
        MassCache.invalidateAll();
    }

    /** Whether a block mass source has been plugged in. */
    public static boolean hasBlockMassSource() {
        return blockMass != NONE;
    }

    /**
     * The mass of one full block of {@code state} in kg, if the source knows it. A source that
     * throws is logged and switched off (block items fall back to the default item weight), so a
     * broken integration can't take inventory scans, and the tick, down with it.
     */
    public static OptionalDouble blockMassKg(BlockState state) {
        Function<BlockState, OptionalDouble> source = blockMass;
        if (source == NONE || state == null) return OptionalDouble.empty();
        try {
            OptionalDouble mass = source.apply(state);
            return mass == null ? OptionalDouble.empty() : mass;
        } catch (RuntimeException | LinkageError e) {
            blockMass = NONE;
            LogOnce.error(Camafy.LOGGER, "camafy-weight-block-mass",
                    "Block mass source failed and is disabled; block items fall back to the default item weight: {}", e.toString());
            return OptionalDouble.empty();
        }
    }
}
