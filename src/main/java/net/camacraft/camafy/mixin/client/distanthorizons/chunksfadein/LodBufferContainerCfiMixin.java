package net.camacraft.camafy.mixin.client.distanthorizons.chunksfadein;

import com.seibel.distanthorizons.api.objects.math.DhApiVec3i;
import net.camacraft.camafy.compat.chunksfadein.ChunksFadeInDhLods;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Distant Horizons 3.4 LOD section, for Chunks Fade In ({@link ChunksFadeInDhLods}, 0.1.145): it keeps Chunks Fade In's
 * fader from when it is made, and its fade goes to the LOD program when DH's terrain pass asks for its buffers (right
 * before DH draws them), where Chunks Fade In's {@code IrisLodBufferContainerMixin} / {@code NoIrisLodBufferContainerMixin}
 * did it on DH 3.3 (left out on 3.4: DH 3.4 made the section's corner a {@code DhApiVec3i}). By name ({@code @Pseudo});
 * applied only while Camafy repairs Chunks Fade In's DH support on DH 3.4 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.LodBufferContainer", remap = false)
public abstract class LodBufferContainerCfiMixin {
    private static final String CAMAFY$SECTION_POS = "com.seibel.distanthorizons.core.pos.DhSectionPos";

    @Shadow(remap = false)
    @Final
    public long pos;
    @Shadow(remap = false)
    @Final
    public DhApiVec3i minCornerBlockPos;

    @Unique
    private Object camafy$cfiFader;
    @Unique
    private int camafy$cfiChunkX;
    @Unique
    private int camafy$cfiChunkZ;
    @Unique
    private int camafy$cfiChunkWidth;

    @Inject(method = "<init>", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$cfiFader(CallbackInfo ci) {
        camafy$cfiFader = ChunksFadeInDhLods.faderFor(pos);
        if (camafy$cfiFader == null) return;
        camafy$cfiChunkX = Math.floorDiv(minCornerBlockPos.x, 16);
        camafy$cfiChunkZ = Math.floorDiv(minCornerBlockPos.z, 16);
        camafy$cfiChunkWidth = ChunksFadeInDhLods.chunkWidth(pos, CAMAFY$SECTION_POS);
    }

    @Inject(method = {
            "getVboOpaqueWrappers()[Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/objects/IDhApiVertexBufferWrapper;",
            "getVboTransparentWrappers()[Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/objects/IDhApiVertexBufferWrapper;",
            "getVboWithoutSsaoWrappers()[Lcom/seibel/distanthorizons/api/interfaces/render/renderDef/objects/IDhApiVertexBufferWrapper;"},
            at = @At("HEAD"), remap = false, require = 0)
    private void camafy$cfiFade(CallbackInfoReturnable<?> cir) {
        ChunksFadeInDhLods.bind(camafy$cfiFader, camafy$cfiChunkX, camafy$cfiChunkZ, camafy$cfiChunkWidth);
    }
}
