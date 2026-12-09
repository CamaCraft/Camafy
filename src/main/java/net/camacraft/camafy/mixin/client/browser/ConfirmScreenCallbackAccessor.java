package net.camacraft.camafy.mixin.client.browser;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.screens.ConfirmScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Patch {@code browser_links} (0.1.147): a confirm screen's answer, which its "Open in my browser" button gives as "yes". */
@Mixin(ConfirmScreen.class)
public interface ConfirmScreenCallbackAccessor {
    @Accessor("callback")
    BooleanConsumer camafy$callback();
}
