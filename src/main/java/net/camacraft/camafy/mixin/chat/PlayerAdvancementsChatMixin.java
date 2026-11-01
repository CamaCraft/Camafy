package net.camacraft.camafy.mixin.chat;

import net.camacraft.camafy.chat.LocalChat;
import net.minecraft.advancements.Advancement;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Local chat (0.1.65): marks the player whose advancement vanilla is announcing, around its
 * {@code broadcastSystemMessage} call, so {@link LocalChat#onSystemBroadcast} can send the line only to players nearby.
 * Two plain injections at the call (before and after), nothing redirected.
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsChatMixin {
    @Shadow
    private ServerPlayer player;

    @Inject(method = "award", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"), require = 0)
    private void camafy$chatAdvancementBefore(Advancement advancement, String criterion, CallbackInfoReturnable<Boolean> cir) {
        LocalChat.announcingAdvancement(player);
    }

    @Inject(method = "award", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"), require = 0)
    private void camafy$chatAdvancementAfter(Advancement advancement, String criterion, CallbackInfoReturnable<Boolean> cir) {
        LocalChat.announcingAdvancement(null);
    }
}
