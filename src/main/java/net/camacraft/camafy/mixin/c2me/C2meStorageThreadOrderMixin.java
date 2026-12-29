package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * C2ME's storage thread takes over the waiting writes before it answers a read
 * ({@link C2meChunkSaves}, patch {@code c2me_chunk_saves}). It works through all
 * waiting reads in one go: a write and then a read of the same chunk (or of its entities) that arrive meanwhile were
 * answered the wrong way round, with the old data from the disk. Plain Mixin, by name, applied only with the C2ME
 * build it was written for ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.ishland.c2me.rewrites.chunkio.common.C2MEStorageThread", remap = false)
public abstract class C2meStorageThreadOrderMixin {

    @Shadow(remap = false)
    private boolean handlePendingWrites() {
        throw new AssertionError();
    }

    /** After a read has been taken off its queue: whatever was written before it was asked for is on the other queue by now. */
    @Inject(method = "handlePendingReads", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/Long2ReferenceLinkedOpenHashMap;containsKey(J)Z", remap = false), remap = false, require = 0)
    private void camafy$writesFirst(CallbackInfoReturnable<Boolean> cir) {
        handlePendingWrites();
    }

    /** Data that is still being written is answered as a copy: the chunk that is loaded from it goes on to change what it got. */
    @ModifyArg(method = "handlePendingReads", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;complete(Ljava/lang/Object;)Z", remap = false), remap = false, require = 0)
    private Object camafy$ownCopy(Object saved) {
        return saved instanceof CompoundTag data ? C2meChunkSaves.copyOf(data) : saved;
    }
}
