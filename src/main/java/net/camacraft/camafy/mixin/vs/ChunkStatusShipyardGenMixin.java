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
 *
 * <p><b>Priority 500, so this runs before other mods' hooks at the same place</b> (0.1.90). Streams Reflowing 2.14.4
 * hooks the head of {@code generate} too and holds the carvers stage of any chunk until its river plan for that
 * 768 blocks of land is ready; at the default priority its hook ran first, so every new ship's patch of the shipyard
 * was planned like new land: 1.9 s of the server thread waiting in {@code ShipAssembler} per ship (0.2 s since),
 * nineteen ships in a row past the watchdog's 60 s. {@code -Dcamafy.shipyardGenTrace=true} logs each stage of each
 * shipyard chunk with the thread it came on: a carvers line from a {@code streamsreflowing} thread means its hook is
 * ahead again.</p>
 */
@Mixin(value = ChunkStatus.class, priority = 500)
public abstract class ChunkStatusShipyardGenMixin {

    private static final boolean TRACE = Boolean.getBoolean("camafy.shipyardGenTrace");

    @Inject(method = "generate", at = @At("HEAD"), cancellable = true)
    private void camafy$shipyardChunkAlone(Executor executor, ServerLevel level, ChunkGenerator generator,
                                           StructureTemplateManager templates, ThreadedLevelLightEngine lightEngine,
                                           Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> toFull,
                                           List<ChunkAccess> chunks,
                                           CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> cir) {
        if (TRACE && !chunks.isEmpty()) {
            net.minecraft.world.level.ChunkPos p = chunks.get(chunks.size() / 2).getPos();
            if (ShipyardChunkGen.inShipyard(p.x, p.z)) org.slf4j.LoggerFactory.getLogger("Camafy").info("[shipyard-gen] {} {} {} chunks={} {}",
                    System.nanoTime() / 1_000_000L, this, p, chunks.size(), Thread.currentThread().getName());
        }
        CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> alone =
                ShipyardChunkGen.generate((ChunkStatus) (Object) this, executor, level, generator, chunks);
        if (alone != null) cir.setReturnValue(alone);
    }
}
