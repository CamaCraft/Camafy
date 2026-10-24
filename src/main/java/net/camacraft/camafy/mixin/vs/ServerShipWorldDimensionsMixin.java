package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.RuntimeDimensions;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.core.api.world.LevelYRange;

import java.util.ArrayList;
import java.util.List;

/**
 * Valkyrien Skies 2.4.11's server ship world (its core's {@code ShipObjectServerWorld}, shadowed to {@code Et} in that
 * build): a dimension added or changed, or chunk updates handed over, between server ticks wait for the next tick's
 * start instead of breaking VS's stage order and stopping the server, and a dimension whose level went away stays until
 * the server stops ({@link RuntimeDimensions}: Multiworld's runtime worlds). VS's own class by that build's name; applied only with VS 2.4.11 ({@code CamafyMixinPlugin}), and
 * nothing happens if the name moves.
 */
@Mixin(targets = "org.valkyrienskies.core.impl.shadow.Et", remap = false)
public abstract class ServerShipWorldDimensionsMixin {

    @Shadow(remap = false)
    public abstract void addDimension(String dimension, LevelYRange yRange, Vector3dc gravity, double seaLevel, double maxY);

    @Shadow(remap = false)
    public abstract void updateDimension(String dimension, Vector3dc gravity, Double seaLevel, Double maxY);

    @Shadow(remap = false)
    public abstract void addTerrainUpdates(String dimension, List<?> updates);

    @Inject(method = "addDimension", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$addInTheTick(String dimension, LevelYRange yRange, Vector3dc gravity, double seaLevel, double maxY,
                                     CallbackInfo ci) {
        if (RuntimeDimensions.alreadyKept(dimension)) {
            ci.cancel();
            return;
        }
        if (RuntimeDimensions.defer("adding", dimension, () -> addDimension(dimension, yRange, gravity, seaLevel, maxY))) ci.cancel();
    }

    @Inject(method = "updateDimension", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$updateInTheTick(String dimension, Vector3dc gravity, Double seaLevel, Double maxY, CallbackInfo ci) {
        if (RuntimeDimensions.defer("updating", dimension, () -> updateDimension(dimension, gravity, seaLevel, maxY))) ci.cancel();
    }

    /**
     * Chunk updates: Fantasy ticks a world it has just made (and Multiworld's {@code /mw debugtick} ticks one), outside
     * the server's tick, and VS's level post-tick then hands over that level's chunk updates out of turn.
     */
    @Inject(method = "addTerrainUpdates", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$chunksInTheTick(String dimension, List<?> updates, CallbackInfo ci) {
        if (!RuntimeDimensions.wouldDefer()) return; // every tick of every level: no copy unless it waits
        List<?> copy = new ArrayList<>(updates);
        if (RuntimeDimensions.defer(null, dimension, () -> addTerrainUpdates(dimension, copy))) ci.cancel();
    }

    @Inject(method = "removeDimension", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$keepWhileRunning(String dimension, CallbackInfo ci) {
        if (RuntimeDimensions.keepRemoved(dimension)) ci.cancel();
    }
}
