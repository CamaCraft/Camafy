package net.camacraft.camafy.compat.chunksfadein;

import com.bawnorton.mixinsquared.api.MixinCanceller;

import java.util.List;
import java.util.Set;

/**
 * Leaves Chunks Fade In's whole Distant Horizons package ({@code com.koteinik.chunksfadein.compat.dh.mixin}) out when
 * {@link ChunksFadeInDh#mode()} is {@link ChunksFadeInDh.Mode#STAND_DOWN} ({@code -Dcamafy.chunksFadeInDhRepair=false}, or
 * Distant Horizons 3.4 or newer, which no longer has the classes the package hooks):
 * DH binds and runs, vanilla chunks still fade in, DH's LODs don't fade and aren't faded into (Chunks Fade In's own code
 * leaves its LOD renderer unset and null-safe then). In the default {@link ChunksFadeInDh.Mode#REPAIR} nothing is
 * cancelled on DH 3.3: {@link ChunksFadeInDhAdjuster} and Camafy's shader-input fix make the package work there. On DH 3.4
 * the repair leaves out the package's six mixins that can't apply there (its LOD renderer and LOD section mixins, with and
 * without Iris, and its two SSAO shader mixins; their Fabric twins too), whose work Camafy's own mixins do
 * ({@link ChunksFadeInDhLods}, 0.1.145).
 * Registered in {@code META-INF/services/com.bawnorton.mixinsquared.api.MixinCanceller}; MixinSquared (nested by Gravity
 * Unbound and others) loads it, and without MixinSquared it never loads. See {@link ChunksFadeInDh} for the why.
 */
public final class ChunksFadeInDhCanceller implements MixinCanceller {
    private static final String CFI_DH_MIXINS = "com.koteinik.chunksfadein.compat.dh.mixin.";
    /** Chunks Fade In's DH mixins that can't apply on DH 3.4, done by Camafy's there (0.1.145). */
    private static final Set<String> REPLACED_ON_DH34 = Set.of(
            CFI_DH_MIXINS + "iris.IrisLodRendererMixin", CFI_DH_MIXINS + "no_iris.NoIrisLodRendererMixin",
            CFI_DH_MIXINS + "iris.IrisLodBufferContainerMixin", CFI_DH_MIXINS + "no_iris.NoIrisLodBufferContainerMixin",
            CFI_DH_MIXINS + "SSAOShaderMixin_forge", CFI_DH_MIXINS + "SSAOShaderMixin_fabric",
            CFI_DH_MIXINS + "SSAOApplyShaderMixin_forge", CFI_DH_MIXINS + "SSAOApplyShaderMixin_fabric");

    @Override
    public boolean shouldCancel(List<String> targetClassNames, String mixinClassName) {
        if (!mixinClassName.startsWith(CFI_DH_MIXINS)) return false;
        ChunksFadeInDh.Mode mode = ChunksFadeInDh.mode();
        return mode == ChunksFadeInDh.Mode.STAND_DOWN
                || mode == ChunksFadeInDh.Mode.REPAIR && ChunksFadeInDh.dh34() && REPLACED_ON_DH34.contains(mixinClassName);
    }
}
