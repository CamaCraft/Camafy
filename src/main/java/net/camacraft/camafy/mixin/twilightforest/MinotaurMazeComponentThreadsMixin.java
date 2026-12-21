package net.camacraft.camafy.mixin.twilightforest;

import net.camacraft.camafy.compat.twilightforest.TwilightWorldgenThreads;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Twilight Forest 4.3.2508's labyrinth maze laid one chunk at a time ({@link TwilightWorldgenThreads}, patch
 * {@code twilight_worldgen_threads}): the head of the piece's {@code postProcess} runs the same call again inside
 * {@link TwilightWorldgenThreads#layMaze} and cancels the outer one, so the maze's shared random and block picker are
 * used by one thread at a time and an exception still leaves the lock. Plain Mixin, by name ({@code @Pseudo}), applied
 * only with Twilight Forest 4.3.2508 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "twilightforest.world.components.structures.minotaurmaze.MinotaurMazeComponent", remap = false)
public abstract class MinotaurMazeComponentThreadsMixin {

    @Inject(method = {"m_213694_", "postProcess"}, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$oneChunkAtATime(WorldGenLevel level, StructureManager manager, ChunkGenerator generator, RandomSource random,
                                        BoundingBox box, ChunkPos chunkPos, BlockPos pos, CallbackInfo ci) {
        if (TwilightWorldgenThreads.laying() || !TwilightWorldgenThreads.on()) return;
        ci.cancel();
        StructurePiece self = (StructurePiece) (Object) this;
        TwilightWorldgenThreads.layMaze(() -> self.postProcess(level, manager, generator, random, box, chunkPos, pos));
    }
}
