package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meStorageWake;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StreamTagVisitor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * C2ME 0.2.0-alpha.13's storage thread is woken after every request, and never sleeps for more than a second
 * ({@link C2meStorageWake}, {@code c2me.storageThreadsAlwaysWake}). C2ME wakes it only when the queue a request goes
 * onto looked empty beforehand, which loses the wake-up when the thread empties the queue and goes to sleep in
 * between; no later read wakes it then. Plain Mixin, by name ({@code @Pseudo}: nothing here needs C2ME to compile or
 * to be installed), every injection optional, and applied only with that C2ME build ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.ishland.c2me.rewrites.chunkio.common.C2MEStorageThread", remap = false)
public abstract class C2meStorageThreadWakeMixin {

    @Shadow(remap = false)
    private void wakeUp() {
        throw new AssertionError();
    }

    @Inject(method = "getChunkData", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$wakeAfterRead(long pos, StreamTagVisitor scanner, CallbackInfoReturnable<CompletableFuture<CompoundTag>> cir) {
        if (C2meStorageWake.on()) {
            wakeUp();
            C2meStorageWake.woke();
        }
    }

    @Inject(method = "setChunkData(JLnet/minecraft/nbt/CompoundTag;)V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$wakeAfterWrite(long pos, CompoundTag nbt, CallbackInfo ci) {
        if (C2meStorageWake.on()) wakeUp();
    }

    @Inject(method = "setChunkData(J[B)V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$wakeAfterRawWrite(long pos, byte[] data, CallbackInfo ci) {
        if (C2meStorageWake.on()) wakeUp();
    }

    /** The thread's sleep between requests: a second at most, so that a wake-up lost on its task queue costs no more. */
    @Redirect(method = "run", at = @At(value = "INVOKE", target = "Ljava/lang/Object;wait()V"), remap = false, require = 0)
    private void camafy$sleepASecondAtMost(Object sync) throws InterruptedException {
        if (C2meStorageWake.on()) sync.wait(1000L);
        else sync.wait();
    }
}
