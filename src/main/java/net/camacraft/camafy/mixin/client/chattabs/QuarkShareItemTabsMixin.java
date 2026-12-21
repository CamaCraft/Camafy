package net.camacraft.camafy.mixin.client.chattabs;

import net.camacraft.camafy.client.chattabs.ChatTabsClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * Patches {@code chat_tabs} and {@code chat_shares_local} (0.1.152): an item a player shows in chat with Quark (its
 * own packet, not a chat message) goes into the tab of the channel the server sent it on, marked by its sharer. By name,
 * for Quark 4.0.
 */
@Pseudo
@Mixin(targets = "org.violetmoon.quark.base.network.message.ShareItemS2CMessage", remap = false)
public abstract class QuarkShareItemTabsMixin {
    @Shadow(remap = false)
    public UUID senderUuid;

    @Inject(method = "lambda$receive$0()V", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$tabsShareStart(CallbackInfo ci) {
        ChatTabsClient.beginShare(senderUuid);
    }

    @Inject(method = "lambda$receive$0()V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$tabsShareEnd(CallbackInfo ci) {
        ChatTabsClient.endShare();
    }
}
