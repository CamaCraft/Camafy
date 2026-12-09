package net.camacraft.camafy.mixin.client.weather;

import com.mojang.blaze3d.shaders.BlendMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The blend mode the game last applied for a shader ({@code BlendMode.lastApplied}), read and set by the patch
 * {@code lightning_blend} ({@code client.weather.LightningBlend}). Plain Mixin.
 */
@Mixin(BlendMode.class)
public interface BlendModeAccessor {
    @Accessor("lastApplied")
    static BlendMode camafy$lastApplied() {
        throw new AssertionError();
    }

    @Accessor("lastApplied")
    static void camafy$setLastApplied(BlendMode mode) {
        throw new AssertionError();
    }
}
