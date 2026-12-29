package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * A chunk whose save C2ME still has under way is read after it ({@link C2meChunkSaves}, patch {@code c2me_chunk_saves}).
 * C2ME overwrites this method, so the priority has to be above its mixin's. Only with the C2ME build it was written for
 * ({@code CamafyMixinPlugin}).
 */
@Mixin(value = ChunkMap.class, priority = 1500)
public abstract class ChunkMapReadAfterSaveMixin implements C2meChunkSaves.Store {

    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    private CompletableFuture<Optional<CompoundTag>> readChunk(ChunkPos pos) {
        throw new AssertionError();
    }

    @Inject(method = "readChunk", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$afterItsSave(ChunkPos pos, CallbackInfoReturnable<CompletableFuture<Optional<CompoundTag>>> cir) {
        CompletableFuture<Void> save = C2meChunkSaves.underWay((ChunkMap) (Object) this, pos);
        if (save != null) cir.setReturnValue(save.thenCompose(done -> C2meChunkSaves.afterTheWait(() -> readChunk(pos))));
    }

    /** The world forgets a chunk here, some ticks before C2ME takes on its save: it stays the answer to questions about it. */
    @Inject(method = "scheduleUnload", at = @At("HEAD"), require = 0)
    private void camafy$dropped(long pos, ChunkHolder holder, CallbackInfo ci) {
        if (holder.getLastAvailable() instanceof LevelChunk chunk) C2meChunkSaves.planned(chunk);
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void camafy$begins(CallbackInfo ci) {
        C2meChunkSaves.closed(level);
    }

    @Inject(method = "close", at = @At("RETURN"), require = 0)
    private void camafy$ends(CallbackInfo ci) {
        C2meChunkSaves.closed(level);
    }

    @Override
    public CompletableFuture<Optional<CompoundTag>> camafy$saved(ChunkPos pos) {
        return readChunk(pos);
    }

    @Override
    public ServerLevel camafy$storedWorld() {
        return level;
    }
}
