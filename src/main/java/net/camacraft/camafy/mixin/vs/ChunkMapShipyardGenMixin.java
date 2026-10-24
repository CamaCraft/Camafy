package net.camacraft.camafy.mixin.vs;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.camacraft.camafy.compat.vs.impl.ShipyardChunkGen;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Valkyrien Skies shipyard chunk's terrain stages ask for no chunks round it ({@link ShipyardChunkGen},
 * {@code valkyrienSkies.shipyardChunksGenerateAlone}): the range vanilla reads from the stage, where it gathers the
 * neighbours a stage needs, is none for it (the light stage keeps its own). A wrap, so C2ME's own redirect of the gathering call just after it (which
 * takes this range as its margin) and any other mod's keep working. Also reads the shipyard switches for the server
 * as each of its chunk maps is built, before any ticket, and tells the world's ticket manager whether the halo rule
 * applies there (not in a world made while the server runs). Applied only with Valkyrien Skies 2.4.11
 * ({@code CamafyMixinPlugin}), which brings MixinExtras.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapShipyardGenMixin {

    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    protected abstract net.minecraft.server.level.DistanceManager getDistanceManager();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void camafy$readShipyardSwitches(CallbackInfo ci) {
        ShipyardChunkGen.open(level.getServer());
        // a world made while the server runs (Multiworld's) keeps vanilla's shipyard chunk loading
        ((ShipyardChunkGen.HaloLevels) getDistanceManager()).camafy$setHaloHere(ShipyardChunkGen.appliesTo(level));
    }

    @WrapOperation(method = "scheduleChunkGeneration",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkStatus;getRange()I"))
    private int camafy$shipyardChunksGenerateAlone(ChunkStatus status, Operation<Integer> original,
                                                  @Local(argsOnly = true) ChunkHolder holder) {
        return ShipyardChunkGen.range(level, holder.getPos(), status, original.call(status));
    }
}
