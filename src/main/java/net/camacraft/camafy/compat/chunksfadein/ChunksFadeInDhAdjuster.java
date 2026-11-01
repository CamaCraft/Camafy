package net.camacraft.camafy.compat.chunksfadein;

import com.bawnorton.mixinsquared.adjuster.tools.AdjustableAnnotationNode;
import com.bawnorton.mixinsquared.adjuster.tools.AdjustableAtNode;
import com.bawnorton.mixinsquared.adjuster.tools.AdjustableInjectNode;
import com.bawnorton.mixinsquared.api.MixinAnnotationAdjuster;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Points Chunks Fade In's {@code avoidClear} injection (its {@code IrisGlDhMetaRendererMixin_forge} and {@code
 * NoIrisGlDhMetaRendererMixin_forge}, and the Fabric twins, which never apply on Forge) at the depth clear Distant
 * Horizons 3.3 makes in {@code GlDhMetaRenderer_forge.setGLState}: {@code ILWJGLService.glClearDepth} instead of DH 3.2's
 * {@code GL33.glClearDepth}. The handler and what it does (Chunks Fade In's own: with SSAO on, only the first colour
 * attachment is drawn to before DH clears) stay Chunks Fade In's; only the {@code @At} target moves, and only in
 * {@link ChunksFadeInDh.Mode#REPAIR}. Registered in {@code
 * META-INF/services/com.bawnorton.mixinsquared.api.MixinAnnotationAdjuster}; MixinSquared adjusts a mixin's annotations
 * just before it is applied to its target, so the change reaches the class DH loads on its {@code DH-PostClientInit}
 * thread. See {@link ChunksFadeInDh} for the why.
 */
public final class ChunksFadeInDhAdjuster implements MixinAnnotationAdjuster {
    private static final String CFI_DH_MIXINS = "com.koteinik.chunksfadein.compat.dh.mixin.";
    private static final String HANDLER = "avoidClear";
    /** DH 3.2's call, as Chunks Fade In 3.0.25 names it. */
    static final String DH32_CLEAR_DEPTH = "Lorg/lwjgl/opengl/GL33;glClearDepth(D)V";
    /** DH 3.3's call (its LWJGL service interface: an invokeinterface, which an INVOKE point matches the same way). */
    static final String DH33_CLEAR_DEPTH = "Lcom/seibel/distanthorizons/lwjgl/ILWJGLService;glClearDepth(D)V";

    @Override
    public AdjustableAnnotationNode adjust(List<String> targetClassNames, String mixinClassName, MethodNode handlerNode,
            AdjustableAnnotationNode annotationNode) {
        if (!mixinClassName.startsWith(CFI_DH_MIXINS) || !HANDLER.equals(handlerNode.name)) return annotationNode;
        if (!(annotationNode instanceof AdjustableInjectNode inject)) return annotationNode;
        if (ChunksFadeInDh.mode() != ChunksFadeInDh.Mode.REPAIR) return annotationNode;
        return inject.withAt(ats -> {
            for (AdjustableAtNode at : ats) {
                if (DH32_CLEAR_DEPTH.equals(at.getTarget())) {
                    at.setTarget(DH33_CLEAR_DEPTH);
                    LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In: {}.{} now injects at DH 3.3's ILWJGLService.glClearDepth",
                            mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1), HANDLER);
                }
            }
            return ats;
        });
    }
}
