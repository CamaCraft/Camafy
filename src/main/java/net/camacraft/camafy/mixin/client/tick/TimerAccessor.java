package net.camacraft.camafy.mixin.client.tick;

import net.minecraft.client.Timer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The client timer's milliseconds a tick, final in 1.20.1 and the rate's provider in 1.20.3. @since 0.1.57 */
@Mixin(Timer.class)
public interface TimerAccessor {
    @Accessor("msPerTick")
    @Mutable
    void camafy$setMsPerTick(float msPerTick);
}
