package net.camacraft.camafy.mixin.client.cursor;

import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Patch {@code cursor_shapes} (0.1.143): whether a box takes typing, for the text cursor over it. */
@Mixin(EditBox.class)
public interface EditBoxEditableAccessor {
    @Accessor("isEditable")
    boolean camafy$isEditable();
}
