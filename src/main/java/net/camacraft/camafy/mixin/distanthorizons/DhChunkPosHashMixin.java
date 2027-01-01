package net.camacraft.camafy.mixin.distanthorizons;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Distant Horizons 3.5 hashes a chunk position with {@code Objects.hash(x, z)}: an array and two boxed numbers each time, and
 * its queue of chunk updates hashes every waiting position to find the nearest. With many chunks waiting that was most of
 * the game's garbage (patch {@code dh_chunk_garbage}). By name ({@code @Pseudo}): a core class of DH's jar; applied only with
 * DH 3.5 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.pos.DhChunkPos", remap = false)
public abstract class DhChunkPosHashMixin {
    @Shadow(remap = false)
    protected int x;
    @Shadow(remap = false)
    protected int z;

    /**
     * @author Camafy
     * @reason the number {@code Objects.hash(x, z)} gives, without what it allocates
     */
    @Overwrite(remap = false)
    public int hashCode() {
        return 31 * (31 + x) + z;
    }
}
