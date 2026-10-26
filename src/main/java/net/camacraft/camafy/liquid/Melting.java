package net.camacraft.camafy.liquid;

import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * What heat turns a block into, for every mod: its melting point and what it becomes (a liquid mod's molten glass,
 * gold or iron; vanilla's water from snow). A liquid mod registers its table ({@link #register}); anything that
 * heats blocks (a star's heat on a ship, a hot liquid beside a block) asks {@link #meltOf} / {@link #meltAt}. The first
 * rule that answers wins. Camafy registers none of its own: what a block melts into belongs to the mod that has the
 * liquid (Flow Fun!).
 *
 * @since 0.1.50
 */
public final class Melting {
    /**
     * A block's melt.
     *
     * @param meltingK the temperature it melts at, kelvin
     * @param result   what it becomes (a liquid's source block, a flowing block, another block)
     */
    public record Melt(double meltingK, Supplier<BlockState> result) {
    }

    /** One mod's table: a block's melt, or null when the mod has none for it. */
    @FunctionalInterface
    public interface Rule {
        @Nullable Melt meltOf(BlockState state);
    }

    private static final List<Rule> RULES = new CopyOnWriteArrayList<>();

    private Melting() {
    }

    public static void register(Rule rule) {
        RULES.add(rule);
    }

    /** The block's melt, or null when nothing melts it (air and liquids never do). */
    public static @Nullable Melt meltOf(BlockState state) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return null;
        for (Rule rule : RULES) {
            Melt m = rule.meltOf(state);
            if (m != null) return m;
        }
        return null;
    }

    /** What the block becomes at {@code kelvin}, or null when it doesn't melt there. */
    public static @Nullable BlockState meltAt(BlockState state, double kelvin) {
        Melt m = meltOf(state);
        return m == null || kelvin <= m.meltingK() ? null : m.result().get();
    }
}
