package net.camacraft.camafy.mixin.client.worldborder;

import net.camacraft.camafy.client.worldborder.WorldBorderHeight;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The world border's walls get a finite height under VS Genesis' infinite far plane (0.1.143, patch
 * {@code world_border_far_plane}; why in {@link WorldBorderHeight}): {@code renderWorldBorder} keeps
 * {@code (double) gameRenderer.getDepthFar()} in its local 12, and the value is taken as it is stored. A
 * {@code @ModifyVariable} stacks with other mods' injections (Oculus marks the pass's head and return); plain Mixin;
 * {@code require = 0}, so a game whose method differs leaves it out.
 */
@Mixin(LevelRenderer.class)
public abstract class WorldBorderHeightMixin {
    @ModifyVariable(method = "renderWorldBorder", at = @At(value = "STORE", ordinal = 0), index = 12, require = 0)
    private double camafy$finiteBorderHeight(double far) {
        return WorldBorderHeight.finite(far);
    }
}
