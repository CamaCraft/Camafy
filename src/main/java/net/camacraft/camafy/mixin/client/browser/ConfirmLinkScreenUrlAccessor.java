package net.camacraft.camafy.mixin.client.browser;

import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Patch {@code browser_links} (0.1.147): the link a confirm screen asks about, for its "Open in my browser" button. */
@Mixin(ConfirmLinkScreen.class)
public interface ConfirmLinkScreenUrlAccessor {
    @Accessor("url")
    String camafy$url();
}
