package net.camacraft.camafy.mixin.c2me;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.camacraft.camafy.compat.c2me.SpareTimeSaves;
import net.minecraft.Util;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * C2ME's autosave in spare time saves the chunks it takes off its list, and holds up no other thread meanwhile
 * ({@link SpareTimeSaves}, patch {@code c2me_spare_time_saves}). The method is C2ME's, so the priority has to be above its
 * mixin's.
 */
@Mixin(value = ChunkMap.class, priority = 1500)
public abstract class ChunkMapSpareTimeSaveMixin {

    @Shadow
    @Final
    ServerLevel level;
    @Shadow
    @Final
    private Long2ObjectLinkedOpenHashMap<ChunkHolder> updatingChunkMap;

    @Unique
    private int camafy$savingTick, camafy$savedInIt;

    @Shadow
    protected abstract boolean saveChunkIfNeeded(ChunkHolder holder);

    /** Answers whether it saved one. C2ME asks every world in turn while it has time, and goes on as long as the last of them did. */
    @Inject(method = "runOneChunkAutoSave", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$saveTheNext(CallbackInfoReturnable<Boolean> cir) {
        if (level.noSave()) { // the owner of the server copies the world just now
            cir.setReturnValue(false);
            return;
        }
        if (!SpareTimeSaves.works()) return;
        int tick = level.getServer().getTickCount();
        if (tick != camafy$savingTick) {
            camafy$savingTick = tick;
            camafy$savedInIt = 0;
        }
        ChunkMap map = (ChunkMap) (Object) this;
        // a server that is behind has no spare time, and still shouldn't lose everything in a crash
        int most = Util.getMillis() > level.getServer().getNextTickTime() ? 1 : SpareTimeSaves.PER_TICK;
        boolean saved = false;
        while (!saved && camafy$savedInIt < most) {
            ChunkPos pos = SpareTimeSaves.next(map);
            if (pos == null) break;
            ChunkHolder holder = updatingChunkMap.get(pos.toLong());
            if (holder == null) continue;
            CompletableFuture<ChunkAccess> toSave = holder.getChunkToSave();
            if (!toSave.isDone()) {
                toSave.whenComplete((chunk, failed) -> SpareTimeSaves.add(map, pos));
                continue;
            }
            if (toSave.isCompletedExceptionally() || !(toSave.getNow(null) instanceof LevelChunk chunk)) continue;
            boolean changed = chunk.isUnsaved();
            saved = saveChunkIfNeeded(holder);
            if (saved) camafy$savedInIt++;
            else if (chunk.isUnsaved()) SpareTimeSaves.add(map, pos); // saved less than ten seconds ago, and changed since
            else if (changed) chunk.setUnsaved(true); // something in it couldn't be saved: the game takes it for saved then
        }
        cir.setReturnValue(saved);
    }

    @Inject(method = "enqueueDirtyChunkPosForAutoSave", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$keepsItsPlace(ChunkPos pos, CallbackInfo ci) {
        if (pos != null && SpareTimeSaves.works() && SpareTimeSaves.waits((ChunkMap) (Object) this, pos)) ci.cancel();
    }
}
