package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.render.GuiEntityRender;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks GUI entity portraits ({@link GuiEntityRender}): the inventory paper doll, the creative
 * inventory's, and every screen that draws an entity through this helper.
 */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenMixin {
    @Inject(method = "renderEntityInInventory(Lnet/minecraft/client/gui/GuiGraphics;IIILorg/joml/Quaternionf;Lorg/joml/Quaternionf;Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At("HEAD"))
    private static void camafy$beginPortrait(GuiGraphics graphics, int x, int y, int scale, Quaternionf pose,
                                             Quaternionf cameraOrientation, LivingEntity entity, CallbackInfo ci) {
        GuiEntityRender.begin();
    }

    @Inject(method = "renderEntityInInventory(Lnet/minecraft/client/gui/GuiGraphics;IIILorg/joml/Quaternionf;Lorg/joml/Quaternionf;Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At("RETURN"))
    private static void camafy$endPortrait(GuiGraphics graphics, int x, int y, int scale, Quaternionf pose,
                                           Quaternionf cameraOrientation, LivingEntity entity, CallbackInfo ci) {
        GuiEntityRender.end();
    }
}
