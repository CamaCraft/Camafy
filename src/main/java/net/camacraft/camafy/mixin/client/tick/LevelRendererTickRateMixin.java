package net.camacraft.camafy.mixin.client.tick;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.3's {@code LevelRenderer} while the game doesn't run normally: its tick count and the rain stand still and
 * the shaders' game time doesn't move between ticks; and a frozen entity is drawn where it is (partial tick 1), not
 * swinging between its last two positions, which 1.21 added for the jitter 1.20.3's frozen entities had.
 *
 * <p>No {@code @ModifyArgs} here: Mixin builds a synthetic {@code Args} class for it that ModLauncher's module
 * loader can't find on Forge 1.20.1 ({@code NoClassDefFoundError: org/spongepowered/asm/synthetic/args/Args$1}).
 *
 * @since 0.1.57
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererTickRateMixin {
    @Shadow @Nullable private ClientLevel level;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenTick(CallbackInfo ci) {
        if (level != null && !TickRates.of(level).runsNormally()) ci.cancel();
    }

    @Inject(method = "tickRain", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenRain(CallbackInfo ci) {
        if (level != null && !TickRates.of(level).runsNormally()) ci.cancel();
    }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderGameTime(JF)V"), index = 1, require = 0)
    private float camafy$frozenShaderTime(float partialTick) {
        return level == null || TickRates.of(level).runsNormally() ? partialTick : 1.0F;
    }

    /** {@code renderEntity}'s partial tick (its one float argument) is 1 for a frozen entity. */
    @ModifyVariable(method = "renderEntity", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private float camafy$frozenEntityPartialTick(float partialTick, Entity entity, double x, double y, double z, float original,
                                                  PoseStack poseStack, MultiBufferSource buffers) {
        return level != null && TickRates.of(level).isEntityFrozen(entity) ? 1.0F : partialTick;
    }
}
