package net.camacraft.camafy.mixin.client.carryon;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.compat.carryon.CarryOnThirdPerson;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Carry On's carried mob keeps the place Carry On gives it in third person ({@link CarryOnThirdPerson}, patch
 * {@code carry_on_third_person}): at the end of {@code CarryRenderHelper.applyEntityTransformations}, where Carry On
 * zeroes the copy's {@code xo} and {@code yo}, its old position is matched to them. Plain Mixin, by name
 * ({@code @Pseudo}): nothing without Carry On, and nothing if a later Carry On renames the method.
 */
@Pseudo
@Mixin(targets = "tschipp.carryon.client.render.CarryRenderHelper", remap = false)
public abstract class CarryRenderHelperSettleMixin {

    @Inject(method = "applyEntityTransformations", at = @At("RETURN"), remap = false, require = 0)
    private static void camafy$settle(Player player, float partialTicks, PoseStack matrix, Entity entity, CallbackInfo ci) {
        CarryOnThirdPerson.settle(entity);
    }
}
