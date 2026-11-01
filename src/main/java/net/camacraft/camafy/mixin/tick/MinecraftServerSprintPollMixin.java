package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.ServerTickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 1.20.3's {@code pollTaskInternal}: chunk tasks are polled between ticks through a sprint too, not only while the
 * loop has time left (a sprint tick has none). Its own mixin at priority 1200 because C2ME's enhanced autosave
 * ({@code MixinMinecraftServer}, priority 1100) overwrites this method and Mixin refuses lower-priority injections
 * into a merged method; where the overwritten body doesn't call {@code haveTime} the redirect is skipped
 * ({@code require = 0}) and C2ME's own idle-task scheduling stands.
 *
 * @since 0.1.57
 */
@Mixin(value = MinecraftServer.class, priority = 1200)
public abstract class MinecraftServerSprintPollMixin {
    @Shadow
    private boolean haveTime() {
        throw new AssertionError();
    }

    @Redirect(method = "pollTaskInternal", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;haveTime()Z"), require = 0)
    private boolean camafy$sprintPollsChunkTasks(MinecraftServer self) {
        return ((ServerTickRateManager) TickRates.of(self)).isSprinting() || haveTime();
    }
}
