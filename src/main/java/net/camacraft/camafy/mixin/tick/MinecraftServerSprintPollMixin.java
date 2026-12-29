package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.ServerTickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1.20.3's {@code pollTaskInternal}: chunk tasks are polled between ticks through a sprint too, not only while the
 * loop has time left (a sprint tick has none). The question is marked just before it is asked and answered where it is
 * asked, in {@code haveTime}, so another mod's change of the same call keeps working. Its own mixin at priority 1200
 * because C2ME's enhanced autosave ({@code MixinMinecraftServer}, priority 1100) overwrites {@code pollTaskInternal} and
 * Mixin refuses lower-priority injections into a merged method. Where an overwritten body doesn't ask for time, nothing
 * is marked and that mod's own scheduling stands.
 *
 * @since 0.1.57
 */
@Mixin(value = MinecraftServer.class, priority = 1200)
public abstract class MinecraftServerSprintPollMixin {
    /** The next {@code haveTime} is the one for the chunk tasks, during a sprint. */
    @Unique
    private boolean camafy$sprintPollsChunkTasks;

    @Inject(method = "pollTaskInternal", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;haveTime()Z"), require = 0)
    private void camafy$chunkTasksNext(CallbackInfoReturnable<Boolean> cir) {
        camafy$sprintPollsChunkTasks = ((ServerTickRateManager) TickRates.of((MinecraftServer) (Object) this)).isSprinting();
    }

    @Inject(method = "haveTime", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$timeForChunkTasks(CallbackInfoReturnable<Boolean> cir) {
        if (!camafy$sprintPollsChunkTasks) return;
        camafy$sprintPollsChunkTasks = false;
        cir.setReturnValue(true);
    }

    @Inject(method = "pollTaskInternal", at = @At("RETURN"), require = 0)
    private void camafy$chunkTasksAsked(CallbackInfoReturnable<Boolean> cir) {
        camafy$sprintPollsChunkTasks = false;
    }
}
