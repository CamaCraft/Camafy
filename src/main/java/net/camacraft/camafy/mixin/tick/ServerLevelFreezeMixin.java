package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1.20.3's {@code ServerLevel.tick} while the game doesn't run normally: the world border, the weather, the day,
 * scheduled block and fluid ticks, raids, block events, the dragon fight and the custom spawners stand still, and no
 * entity ticks but players and what they ride. Sleeping through the night, the sky brightness, chunk loading,
 * players and packets go on as 1.20.3's do.
 *
 * <p>Only injections, no redirects: the world border's, the raids', the dragon fight's and the level ticks' own
 * {@code tick} methods cancel themselves while {@link TickRates#inFrozenLevelTick()} (set here around the level's
 * tick). A redirect of their calls would be a startup crash for any other mod redirecting the same call (Mixin lets
 * one redirect per call, and Camafy's config is applied before most).
 *
 * @since 0.1.57
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelFreezeMixin {
    @Unique
    private boolean camafy$runsNormally() {
        return TickRates.of((ServerLevel) (Object) this).runsNormally();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void camafy$enterTick(CallbackInfo ci) {
        TickRates.enterLevelTick(!camafy$runsNormally());
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void camafy$exitTick(CallbackInfo ci) {
        TickRates.exitLevelTick();
    }

    @Inject(method = "advanceWeatherCycle", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenWeather(CallbackInfo ci) {
        if (!camafy$runsNormally()) ci.cancel();
    }

    @Inject(method = "tickTime", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenTime(CallbackInfo ci) {
        if (!camafy$runsNormally()) ci.cancel();
    }

    @Inject(method = "runBlockEvents", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenBlockEvents(CallbackInfo ci) {
        if (!camafy$runsNormally()) ci.cancel();
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenEntity(Entity entity, CallbackInfo ci) {
        if (TickRates.of((ServerLevel) (Object) this).isEntityFrozen(entity)) ci.cancel();
    }

    /** The chunk tick's custom spawners (phantoms, patrols, cats, the wandering trader). */
    @Inject(method = "tickCustomSpawners", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenCustomSpawners(CallbackInfo ci) {
        if (!camafy$runsNormally()) ci.cancel();
    }

    /** No chunk is ticked in a frozen chunk tick (its spawning, random ticks and inhabited time: 1.20.3 skips the whole loop). */
    @Inject(method = "isNaturalSpawningAllowed(Lnet/minecraft/world/level/ChunkPos;)Z", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenChunkTick(ChunkPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (TickRates.inFrozenChunkTick()) cir.setReturnValue(false);
    }
}
