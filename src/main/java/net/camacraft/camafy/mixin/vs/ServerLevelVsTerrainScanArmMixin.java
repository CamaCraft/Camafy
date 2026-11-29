package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.VsTerrainScan;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code vs_terrain_scan} ({@link VsTerrainScan}): arms the world's chunk map for Valkyrien Skies' terrain
 * walk. Priority 900, so this callback at the end of the world's tick is placed before VS 2.4.11's own there (priority
 * 1000: Mixin applies the lower priority first, and each callback at the same return goes after the ones before it);
 * {@code ServerLevelVsTerrainScanDisarmMixin} (priority 1100) disarms it after VS's. Applied only with VS 2.4.11.
 */
@Mixin(value = ServerLevel.class, priority = 900)
public abstract class ServerLevelVsTerrainScanArmMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void camafy$armVsTerrainWalk(java.util.function.BooleanSupplier hasTime, CallbackInfo ci) {
        VsTerrainScan.arm(((ServerLevel) (Object) this).getChunkSource().chunkMap);
    }
}
