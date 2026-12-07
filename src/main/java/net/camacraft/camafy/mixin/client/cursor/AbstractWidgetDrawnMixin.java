package net.camacraft.camafy.mixin.client.cursor;

import net.camacraft.camafy.client.cursor.CursorShapes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Patch {@code cursor_shapes} (0.1.144): notes each widget drawn under the mouse while a screen is drawn, so that
 * widgets no screen lists as a child (JEI's overlay buttons, a screen's buttons drawn by hand) get their cursor too.
 * A {@code @ModifyVariable} on the mouse's x that hands it back unchanged: no allocation per widget, and it stacks with
 * other mods' changes; nothing is done while no screen is drawn.
 */
@Mixin(AbstractWidget.class)
public abstract class AbstractWidgetDrawnMixin {
    @ModifyVariable(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int camafy$cursorDrawn(int mouseX, GuiGraphics graphics, int mouseXArg, int mouseY, float partialTick) {
        CursorShapes.drawn((AbstractWidget) (Object) this, graphics, mouseX, mouseY);
        return mouseX;
    }
}
