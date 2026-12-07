package net.camacraft.camafy.client.textfilter;

import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * What {@code mixin.client.textfilter.MutableComponentFilterMixin} adds to every component: the component as the text
 * filter shows it, remembered on the component itself with the filter's generation, so a component drawn every frame
 * (a widget's label, a cached sign line) is looked at once per change of the lists or the mode.
 */
public interface FilteredText {
    /** The component to show for this one as of generation {@code gen} (itself when clean), or null when not yet worked out. */
    @Nullable
    MutableComponent camafy$shown(int gen);

    void camafy$setShown(int gen, MutableComponent shown);
}
