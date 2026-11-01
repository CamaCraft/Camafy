package net.camacraft.camafy.compat.chunksfadein;

import com.bawnorton.mixinsquared.api.MixinCanceller;

import java.util.List;

/**
 * Leaves Chunks Fade In's whole Distant Horizons package ({@code com.koteinik.chunksfadein.compat.dh.mixin}) out when
 * {@link ChunksFadeInDh#mode()} is {@link ChunksFadeInDh.Mode#STAND_DOWN} ({@code -Dcamafy.chunksFadeInDhRepair=false}):
 * DH binds and runs, vanilla chunks still fade in, DH's LODs don't fade and aren't faded into (Chunks Fade In's own code
 * leaves its LOD renderer unset and null-safe then). In the default {@link ChunksFadeInDh.Mode#REPAIR} nothing is
 * cancelled: {@link ChunksFadeInDhAdjuster} and Camafy's shader-input fix make the package work on DH 3.3 instead.
 * Registered in {@code META-INF/services/com.bawnorton.mixinsquared.api.MixinCanceller}; MixinSquared (nested by Gravity
 * Unbound and others) loads it, and without MixinSquared it never loads. See {@link ChunksFadeInDh} for the why.
 */
public final class ChunksFadeInDhCanceller implements MixinCanceller {
    private static final String CFI_DH_MIXINS = "com.koteinik.chunksfadein.compat.dh.mixin.";

    @Override
    public boolean shouldCancel(List<String> targetClassNames, String mixinClassName) {
        return mixinClassName.startsWith(CFI_DH_MIXINS) && ChunksFadeInDh.mode() == ChunksFadeInDh.Mode.STAND_DOWN;
    }
}
