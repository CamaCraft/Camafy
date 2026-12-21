package net.camacraft.camafy.mixin.client.textfilter;

import net.camacraft.camafy.client.textfilter.ClientTextFilter;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The client's text filter (0.1.143) where text is wrapped or measured as a component: {@code Font.split} lays out
 * sign text, book pages, wrapped tooltips and the text of server screens and dashboards, and {@code Font.width} sizes
 * them, so the words of the filtered form are what is wrapped and measured. Since 0.1.152 also {@code Font.drawInBatch}
 * of a whole component (name tags of every entity and player, the score below a name): vanilla lays it out through
 * {@code getVisualOrderText} (filtered by {@code MutableComponentFilterMixin}), but Modern UI overwrites that method
 * and lays the component out itself, so a stand or pet named with a listed word showed it as typed in every mode. A
 * {@code @ModifyVariable} on the argument: it stacks with other mods' injections and applies to Modern UI's overwritten
 * body too. Nothing is done while the filter is inactive (no lists from the server, or the mode {@code show}).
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

    @ModifyVariable(method = "drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I",
            at = @At("HEAD"), argsOnly = true)
    private Component camafy$filterDraw(Component text) {
        if (!ClientTextFilter.active() || text == null) return text;
        return text instanceof MutableComponent m ? ClientTextFilter.shown(m) : ClientTextFilter.filter(text);
    }
}
