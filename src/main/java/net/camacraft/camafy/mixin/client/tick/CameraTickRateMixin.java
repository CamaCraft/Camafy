package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 1.20.3's {@code GameRenderer.renderLevel} sets the camera up at partial tick 1 when the entity it rides is frozen
 * (a spectated mob while the game is frozen): the camera's own {@code setup} takes it here, for every caller.
 *
 * @since 0.1.57
 */
@Mixin(Camera.class)
public abstract class CameraTickRateMixin {
    @ModifyVariable(method = "setup", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private float camafy$frozenEntityPartialTick(float partialTick, BlockGetter level, Entity entity, boolean detached, boolean mirrored, float original) {
        if (entity != null && level instanceof Level l && TickRates.of(l).isEntityFrozen(entity)) return 1.0F;
        return partialTick;
    }
}
