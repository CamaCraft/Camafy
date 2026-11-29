package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.VsTerrainScan;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code vs_terrain_scan} ({@link VsTerrainScan}): disarms the chunk map after Valkyrien Skies' terrain walk
 * (priority 1100: after VS 2.4.11's callback at the end of the world's tick), and at the start of every world tick, so
 * a walk VS never made (its handler threw) can't hand the short list to vanilla's chunk tick. Applied only with VS 2.4.11.
 */
@Mixin(value = ServerLevel.class, priority = 1100)
public abstract class ServerLevelVsTerrainScanDisarmMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void camafy$disarmBeforeTick(java.util.function.BooleanSupplier hasTime, CallbackInfo ci) {
        VsTerrainScan.disarm();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void camafy$disarmAfterVs(java.util.function.BooleanSupplier hasTime, CallbackInfo ci) {
        VsTerrainScan.disarm();
    }
}
