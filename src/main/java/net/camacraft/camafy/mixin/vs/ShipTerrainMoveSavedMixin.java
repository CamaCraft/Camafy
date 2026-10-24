package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Valkyrien Skies 2.4.11 bug ({@code valkyrienSkies.shipTerrainMovesSaved}): when a ship changes dimension (VS
 * Genesis carrying it into space and down onto a planet, a portal), VS's {@code moveTerrainAcrossDimensions} copies
 * each of its shipyard chunks into the new dimension ({@code copyChunkFromOtherDimension}, merged into
 * {@link LevelChunk} by VS's {@code MixinLevelChunk}) and empties the old one ({@code clearChunk}), and neither marks
 * the chunk unsaved: they set its light correct ({@code setLightCorrect}, {@code m_8094_}) where {@code setUnsaved}
 * ({@code m_8092_}) was meant. A copied chunk that unloads before a block in it changes is dropped without being
 * written, and the next load reads what the disk had: air. VS loads a ship that lands in a world made while the server
 * ran (Multiworld) a few ticks late, and its chunks unloaded in that gap: the ship flew on with its physics but no
 * blocks, and Create's seat, finding no seat block, let its rider go at the shipyard's coordinates clamped to the world
 * border (harness {@code mw_genesis}, 2026-10-23). Both now mark the chunk unsaved, so it is written when it unloads (a
 * cleared one too, so the old dimension's save doesn't keep the ship's blocks). Runs after VS's mixin (priority 1500;
 * the methods are VS's own, not remapped) and only with VS 2.4.11 ({@code CamafyMixinPlugin}); {@code require = 0}.
 */
@Mixin(value = LevelChunk.class, priority = 1500)
public abstract class ShipTerrainMoveSavedMixin {

    @Inject(method = "copyChunkFromOtherDimension", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$saveTheCopy(CallbackInfo ci) {
        if (CamafyConfig.shipTerrainMovesSaved()) ((LevelChunk) (Object) this).setUnsaved(true);
    }

    @Inject(method = "clearChunk()V", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$saveTheClear(CallbackInfo ci) {
        if (CamafyConfig.shipTerrainMovesSaved()) ((LevelChunk) (Object) this).setUnsaved(true);
    }
}
