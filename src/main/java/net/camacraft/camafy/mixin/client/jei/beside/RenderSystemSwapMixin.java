package net.camacraft.camafy.mixin.client.jei.beside;

import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the game thread waits for the graphics card, JEI's start goes on. */
@Mixin(value = RenderSystem.class, remap = false)
public abstract class RenderSystemSwapMixin {
    @Inject(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V"), remap = false, require = 0)
    private static void camafy$beforeSwap(long window, CallbackInfo ci) {
        JeiBeside.beforeSwap();
    }

    @Inject(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", shift = At.Shift.AFTER), remap = false, require = 0)
    private static void camafy$afterSwap(long window, CallbackInfo ci) {
        JeiBeside.afterSwap();
    }
}
