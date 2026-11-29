package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.VsTerrainScan;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code vs_terrain_scan} ({@link VsTerrainScan}): Valkyrien Skies 2.4.11's terrain handler (the first walk
 * while the world is armed round it) is answered with the chunks that have a ticket of their own instead of every
 * chunk holder of the world; vanilla's chunk tick and every other caller get the whole map as before. A cancellable inject at the head (no redirect), so another mod's
 * change to the method still applies to every other call. Applied only with Valkyrien Skies 2.4.11
 * ({@code CamafyMixinPlugin}) and only while the patch is on.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapVsTerrainScanMixin {

    @Inject(method = "getChunks", at = @At("HEAD"), cancellable = true)
    private void camafy$vsTicketedChunksOnly(CallbackInfoReturnable<Iterable<ChunkHolder>> cir) {
        ChunkMap self = (ChunkMap) (Object) this;
        if (VsTerrainScan.take(self)) cir.setReturnValue(VsTerrainScan.ticketed(self));
    }
}
