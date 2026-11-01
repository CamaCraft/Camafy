package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 1.20.3's {@code IntegratedServer.isPaused}: a sprint waits while the single-player game is paused. @since 0.1.57 */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerPausedMixin implements TickRates.Pausable {
    @Shadow private boolean paused;

    @Override
    public boolean camafy$isPaused() {
        return paused;
    }
}
