package net.camacraft.camafy.liquid.logging;

import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A view of the world that isn't a {@code Level} but reads one (the client's chunk-render regions,
 * vanilla's and Embeddium's): the level behind it, so {@link FluidLogging} finds a fluid-logged
 * block's record from it.
 *
 * @since 0.1.22
 */
public interface FluidLogView {
    @Nullable
    Level camafy$level();
}
