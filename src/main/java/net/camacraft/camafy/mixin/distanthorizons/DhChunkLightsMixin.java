package net.camacraft.camafy.mixin.distanthorizons;

import net.camacraft.camafy.compat.distanthorizons.DhLightSources;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.BiConsumer;

/**
 * Distant Horizons 3.5 lists a chunk's light sources with the game's own search, which makes a new position for every block
 * it looks at. Camafy's search is run in its place (patch {@code dh_chunk_garbage}, {@link DhLightSources}). By name
 * ({@code @Pseudo}): a class of DH's jar; applied only with DH 3.5 ({@code CamafyMixinPlugin}). The call is DH's own, in its
 * own class: no other mod's injection is on it.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper_forge", remap = false)
public abstract class DhChunkLightsMixin {
    @Redirect(method = "getWorldBlockLightPosList", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;m_284254_(Ljava/util/function/BiConsumer;)V", remap = false))
    private void camafy$lightsWithoutGarbage(ChunkAccess chunk, BiConsumer<BlockPos, BlockState> consumer) {
        DhLightSources.find(chunk, consumer);
    }
}
