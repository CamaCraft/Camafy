package net.camacraft.camafy.mixin.client.text;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Patch {@code text_selection} (0.1.146): the bounds of a line of the game's multi-line text box (its record is not
 * visible outside the game's package), for placing the cursor where a click or drag is.
 */
@Mixin(targets = "net.minecraft.client.gui.components.MultilineTextField$StringView")
public interface StringViewAccessor {
    @Accessor("beginIndex")
    int camafy$beginIndex();

    @Accessor("endIndex")
    int camafy$endIndex();
}
