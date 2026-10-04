package net.camacraft.camafy.mixin.vs;

import com.mojang.datafixers.util.Either;
import net.camacraft.camafy.compat.vs.impl.ShipyardChunkGen;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * The generation stages that read a chunk's neighbours do nothing for a shipyard chunk that was scheduled alone
 * ({@link ShipyardChunkGen}, {@code valkyrienSkies.shipyardChunksGenerateAlone}); everything else runs as before.
 * At the head of {@code generate}, which C2ME overwrites: an injection lands in whichever body is there. Applied only
 * with Valkyrien Skies 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(ChunkStatus.class)
public abstract class ChunkStatusShipyardGenMixin {

    @Inject(method = "generate", at = @At("HEAD"), cancellable = true)
    private void camafy$shipyardChunkAlone(Executor executor, ServerLevel level, ChunkGenerator generator,
                                           StructureTemplateManager templates, ThreadedLevelLightEngine lightEngine,
                                           Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> toFull,
                                           List<ChunkAccess> chunks,
                                           CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> cir) {
        CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> alone =
                ShipyardChunkGen.generate((ChunkStatus) (Object) this, executor, level, generator, chunks);
        if (alone != null) cir.setReturnValue(alone);
    }
}
