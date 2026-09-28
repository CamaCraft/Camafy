package net.camacraft.camafy.mixin.weather;

import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sets the weather context while the server ticks a chunk (lightning, snow layers, ice, cauldrons,
 * random ticks), an entity or its passengers (mob AI, tridents, fire on entities) and a scheduled
 * block tick (fire). Plain injections at the head and every return, so other mods' injections
 * into the same methods are unaffected.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelWeatherMixin {
    @Inject(method = "tickChunk", at = @At("HEAD"))
    private void camafy$chunkWeather(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        WeatherHooks.enterChunk((ServerLevel) (Object) this, chunk);
    }

    @Inject(method = "tickChunk", at = @At("RETURN"))
    private void camafy$chunkWeatherEnd(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        WeatherHooks.afterChunkTick((ServerLevel) (Object) this, chunk);
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"))
    private void camafy$entityWeather(Entity entity, CallbackInfo ci) {
        WeatherHooks.enterEntity((ServerLevel) (Object) this, entity);
    }

    @Inject(method = "tickNonPassenger", at = @At("RETURN"))
    private void camafy$entityWeatherEnd(Entity entity, CallbackInfo ci) {
        WeatherHooks.exit((ServerLevel) (Object) this);
    }

    @Inject(method = "tickPassenger", at = @At("HEAD"))
    private void camafy$passengerWeather(Entity vehicle, Entity passenger, CallbackInfo ci) {
        WeatherHooks.enterEntity((ServerLevel) (Object) this, passenger);
    }

    @Inject(method = "tickPassenger", at = @At("RETURN"))
    private void camafy$passengerWeatherEnd(Entity vehicle, Entity passenger, CallbackInfo ci) {
        WeatherHooks.enterEntity((ServerLevel) (Object) this, vehicle);
    }

    @Inject(method = "tickBlock", at = @At("HEAD"))
    private void camafy$blockWeather(BlockPos pos, Block block, CallbackInfo ci) {
        WeatherHooks.enterPos((ServerLevel) (Object) this, pos);
    }

    @Inject(method = "tickBlock", at = @At("RETURN"))
    private void camafy$blockWeatherEnd(BlockPos pos, Block block, CallbackInfo ci) {
        WeatherHooks.exit((ServerLevel) (Object) this);
    }
}
