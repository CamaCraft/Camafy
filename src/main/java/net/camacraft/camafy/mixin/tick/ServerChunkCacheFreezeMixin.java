package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * Marks the chunk source's tick as frozen ({@link TickRates#inFrozenChunkTick()}) while 1.20.3's
 * {@code ServerChunkCache.tick(haveTime, true)} would run with the game not running normally: the distance manager's
 * ticket aging and forced ticks and the level's chunk ticking then stand down in their own methods
 * ({@link DistanceManagerFreezeMixin}, {@link ServerLevelFreezeMixin}); chunks still load, unload and send their
 * block changes.
 *
 * @since 0.1.57
 */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheFreezeMixin {
    @Shadow @Final ServerLevel level;

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;Z)V", at = @At("HEAD"))
    private void camafy$enterTick(BooleanSupplier haveTime, boolean tickChunks, CallbackInfo ci) {
        TickRates.enterChunkTick(tickChunks && !TickRates.of(level).runsNormally());
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;Z)V", at = @At("RETURN"))
    private void camafy$exitTick(BooleanSupplier haveTime, boolean tickChunks, CallbackInfo ci) {
        TickRates.exitChunkTick();
    }
}
