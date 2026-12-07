package net.camacraft.camafy.mixin.client.textfilter;

import net.camacraft.camafy.client.textfilter.ClientTextFilter;
import net.camacraft.camafy.client.textfilter.FilteredText;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The client's text filter (0.1.143) where a component is laid out for drawing: {@code getVisualOrderText} is what
 * {@code GuiGraphics.drawString} and {@code drawCenteredString}, {@code Font.drawInBatch} (name tags) and the tooltip
 * code call on a component, so a listed word in a name tag, a tooltip, the tab list, a title or a menu is censored or
 * swapped here. The filtered form is remembered on the component for the filter's generation; a component that is clean
 * (nearly all) costs one cache lookup the first time and a field compare after. Nothing while nothing is filtered.
 */
@Mixin(MutableComponent.class)
public abstract class MutableComponentFilterMixin implements FilteredText {
    @Unique
    private int camafy$gen = -1;
    @Unique
    @Nullable
    private MutableComponent camafy$shown;

    @Override
    @Nullable
    public MutableComponent camafy$shown(int gen) {
        return camafy$gen == gen ? camafy$shown : null;
    }

    @Override
    public void camafy$setShown(int gen, MutableComponent shown) {
        camafy$gen = gen;
        camafy$shown = shown;
    }

    @Inject(method = "getVisualOrderText", at = @At("HEAD"), cancellable = true)
    private void camafy$filtered(CallbackInfoReturnable<FormattedCharSequence> cir) {
        if (!ClientTextFilter.active()) return;
        Component shown = ClientTextFilter.shown((MutableComponent) (Object) this);
        if (shown != (Object) this) cir.setReturnValue(shown.getVisualOrderText());
    }
}
