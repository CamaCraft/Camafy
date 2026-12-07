package net.camacraft.camafy.mixin.client.cursor;

import net.camacraft.camafy.client.cursor.CursorShapes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Patch {@code cursor_shapes} (0.1.144): a text box drawn without the widget's own {@code render} (JEI draws its search
 * box straight through {@code renderWidget}) is noted as drawn under the mouse as well. See
 * {@link AbstractWidgetDrawnMixin}; a box drawn through {@code render} is noted twice, which changes nothing.
 */
@Mixin(EditBox.class)
public abstract class EditBoxDrawnMixin {
    @ModifyVariable(method = "renderWidget(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int camafy$cursorDrawn(int mouseX, GuiGraphics graphics, int mouseXArg, int mouseY, float partialTick) {
        CursorShapes.drawn((AbstractWidget) (Object) this, graphics, mouseX, mouseY);
        return mouseX;
    }
}
