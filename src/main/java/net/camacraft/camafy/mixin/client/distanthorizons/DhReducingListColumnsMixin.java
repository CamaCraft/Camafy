package net.camacraft.camafy.mixin.client.distanthorizons;

import net.camacraft.camafy.client.season.dh.DhLodColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.4 cuts a LOD column with too many vertical slices down in {@code reduce(int)}, and its last
 * steps stretch a floating slice down to the ground. Camafy's order is run in its place (patch
 * {@code dh_lod_columns}, {@link DhLodColumns}); when that declines, Distant Horizons' own goes on. By name
 * ({@code @Pseudo}): a core class of DH's jar; applied only with DH 3.4 and 3.5 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.util.RenderDataPointReducingList", remap = false)
public abstract class DhReducingListColumnsMixin {
    @Inject(method = "reduce(I)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$keepFloatingSlices(int target, CallbackInfo ci) {
        if (DhLodColumns.reduce(this, target)) ci.cancel();
    }
}
