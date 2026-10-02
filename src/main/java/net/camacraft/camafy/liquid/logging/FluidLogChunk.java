package net.camacraft.camafy.liquid.logging;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * What {@code LevelChunk} carries for fluid-logging (added by {@code mixin.liquid.LevelChunkFluidLogMixin}):
 * which fluid each fluid-logged block of the chunk holds, by packed block position. The map is never
 * changed in place: a change publishes a new map (copy on write), so worker threads (chunk meshing)
 * read it without locks. Null while the chunk has none, the common case.
 *
 * @since 0.1.22
 */
public interface FluidLogChunk {
    @Nullable
    Long2ObjectMap<Fluid> camafy$fluidLogs();

    void camafy$setFluidLogs(@Nullable Long2ObjectMap<Fluid> logs);
}
