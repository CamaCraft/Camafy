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
 * thread. DH 3.4 makes the same call there, so the same move holds on it.
 *
 * <p>On DH 3.4 (0.1.145) it also takes the injection out of Chunks Fade In's {@code GlDhTerrainShaderProgramMixin_forge}
 * (and its Fabric twin) that hands each LOD section to its fader, {@code modifyRender}: it captures DH 3.3's local
 * {@code bufferContainer} as a {@code LodBufferContainer}, which DH 3.4's loop holds as an {@code IDhApiTerrainBufferContainer}
 * named {@code apiBufferContainer}, and the required injection would fail. The injection is made optional and pointed at
 * a call DH never makes, so it matches nothing and its local is never looked for (left in place rather than removed: a
 * removed annotation would be handed on as null to any other mod's adjuster). Camafy hands the sections to their faders
 * instead ({@link ChunksFadeInDhLods}). The rest of that mixin (its uniforms) applies as shipped. See
 * {@link ChunksFadeInDh} for the why.
 */
public final class ChunksFadeInDhAdjuster implements MixinAnnotationAdjuster {
    private static final String CFI_DH_MIXINS = "com.koteinik.chunksfadein.compat.dh.mixin.";
    private static final String HANDLER = "avoidClear";
    /** The injection in Chunks Fade In's terrain program mixin that names DH 3.3's loop local (taken out on DH 3.4). */
    private static final String SECTION_HANDLER = "modifyRender";
    /** A call DH's terrain loop never makes: where that injection is pointed on DH 3.4. */
    private static final String NEVER_CALLED = "Lnet/camacraft/camafy/compat/chunksfadein/ChunksFadeInDhAdjuster;neverCalled()V";
    /** DH 3.2's call, as Chunks Fade In 3.0.25 names it. */
    static final String DH32_CLEAR_DEPTH = "Lorg/lwjgl/opengl/GL33;glClearDepth(D)V";
    /** DH 3.3's call (its LWJGL service interface: an invokeinterface, which an INVOKE point matches the same way). */
    static final String DH33_CLEAR_DEPTH = "Lcom/seibel/distanthorizons/lwjgl/ILWJGLService;glClearDepth(D)V";

    @Override
    public AdjustableAnnotationNode adjust(List<String> targetClassNames, String mixinClassName, MethodNode handlerNode,
            AdjustableAnnotationNode annotationNode) {
        if (!mixinClassName.startsWith(CFI_DH_MIXINS)) return annotationNode;
        if (!(annotationNode instanceof AdjustableInjectNode inject)) return annotationNode;
        if (ChunksFadeInDh.mode() != ChunksFadeInDh.Mode.REPAIR) return annotationNode;
        if (SECTION_HANDLER.equals(handlerNode.name) && ChunksFadeInDh.dh34()
                && mixinClassName.startsWith(CFI_DH_MIXINS + "GlDhTerrainShaderProgramMixin_")) {
            LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In: {}.{} matches nothing on DH 3.4 (Camafy hands LOD sections to their faders)",
                    mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1), SECTION_HANDLER);
            return inject.withRequire(require -> 0).withAt(ats -> {
                for (AdjustableAtNode at : ats) at.setTarget(NEVER_CALLED);
                return ats;
            });
        }
        if (!HANDLER.equals(handlerNode.name)) return annotationNode;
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
