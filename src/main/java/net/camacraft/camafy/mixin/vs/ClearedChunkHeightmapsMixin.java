package net.camacraft.camafy.mixin.vs;

import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.EnumSet;

/**
 * A Valkyrien Skies 2.4.11 bug: when a ship changes dimension (VS Genesis carrying it into space and
 * back, a portal), VS's {@code moveTerrainAcrossDimensions} copies the ship's shipyard chunks to the
 * new dimension and then calls {@code clearChunk()} on the old ones, which its {@code MixinLevelChunk}
 * merges into {@link LevelChunk}: that empties the chunk's sections <em>and its heightmap map</em>,
 * and nothing primes the heightmaps again (its sibling {@code copyChunkFromOtherDimension} does). The
 * chunk stays loaded until it unloads, and every {@code setBlock} into it throws a
 * NullPointerException inside {@code LevelChunk.setBlockState}, which updates four heightmaps on each
 * write. Lively Lighting, projecting a light from the ship into its old chunks, crashed the owner's
 * server twice that way on 2026-10-01.
 *
 * <p>This primes the four heightmaps a full chunk keeps (the ones {@code setBlockState} updates) at
 * the end of {@code clearChunk}, over the now empty sections, so the chunk is an ordinary empty chunk
 * again. {@code clearChunk} isn't a vanilla method: VS's mixin adds it, so this one runs after VS's
 * (priority 1500 against VS's default 1000; Mixin lets a later mixin inject into a method an earlier
 * one merged) and doesn't remap the name. Applied only with VS 2.4.11 ({@code CamafyMixinPlugin});
 * {@code require = 0} so a VS whose own mixin didn't apply can't stop the game from starting.</p>
 */
@Mixin(value = LevelChunk.class, priority = 1500)
public abstract class ClearedChunkHeightmapsMixin {
    @Inject(method = "clearChunk()V", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$primeHeightmapsAfterClear(CallbackInfo ci) {
        Heightmap.primeHeightmaps((LevelChunk) (Object) this, EnumSet.of(
                Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE));
    }
}
