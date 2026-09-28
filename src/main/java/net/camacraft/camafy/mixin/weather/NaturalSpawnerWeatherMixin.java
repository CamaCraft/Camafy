package net.camacraft.camafy.mixin.weather;

import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mob spawning runs outside {@code tickChunk}; this gives it the chunk's weather context, so
 * monsters spawn in the dark of a local thunderstorm ({@code Monster.isDarkEnoughToSpawn} asks
 * {@code isThundering}) and not under a clear sky next door.
 */
@Mixin(NaturalSpawner.class)
public abstract class NaturalSpawnerWeatherMixin {
    @Inject(method = "spawnForChunk", at = @At("HEAD"))
    private static void camafy$spawnWeather(ServerLevel level, LevelChunk chunk, NaturalSpawner.SpawnState state,
                                            boolean friendlies, boolean monsters, boolean forcedDespawn, CallbackInfo ci) {
        WeatherHooks.enterChunk(level, chunk);
    }

    @Inject(method = "spawnForChunk", at = @At("RETURN"))
    private static void camafy$spawnWeatherEnd(ServerLevel level, LevelChunk chunk, NaturalSpawner.SpawnState state,
                                               boolean friendlies, boolean monsters, boolean forcedDespawn, CallbackInfo ci) {
        WeatherHooks.exit(level);
    }
}
