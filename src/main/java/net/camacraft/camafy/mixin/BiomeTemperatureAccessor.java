package net.camacraft.camafy.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's private height-adjusted (and cached) biome temperature, for {@code season.Seasons.temperature}. */
@Mixin(Biome.class)
public interface BiomeTemperatureAccessor {
    @Invoker("getTemperature")
    float camafy$temperature(BlockPos pos);
}
