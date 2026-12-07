package net.camacraft.camafy.mixin.client.textfilter;

import net.camacraft.camafy.client.textfilter.ClientTextFilter;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The client's text filter (0.1.143) where text is wrapped or measured as a component: {@code Font.split} lays out
 * sign text, book pages, wrapped tooltips and the text of server screens and dashboards, and {@code Font.width} sizes
 * them, so the words of the filtered form are what is wrapped and measured. A {@code @ModifyVariable} on the argument:
 * it stacks with other mods' injections.
 */
@Mixin(Font.class)
public abstract class FontFilterMixin {
    @ModifyVariable(method = "split(Lnet/minecraft/network/chat/FormattedText;I)Ljava/util/List;", at = @At("HEAD"), argsOnly = true)
    private FormattedText camafy$filterSplit(FormattedText text) {
        return ClientTextFilter.filterText(text);
    }

    @ModifyVariable(method = "width(Lnet/minecraft/network/chat/FormattedText;)I", at = @At("HEAD"), argsOnly = true)
    private FormattedText camafy$filterWidth(FormattedText text) {
        return ClientTextFilter.filterText(text);
    }
}
