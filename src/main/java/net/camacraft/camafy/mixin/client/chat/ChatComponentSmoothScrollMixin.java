package net.camacraft.camafy.mixin.client.chat;

import net.camacraft.camafy.client.chat.ChatView;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Patch {@code chat_smooth_scroll} (0.1.143): the open chat glides between scroll positions ({@link ChatView}). While
 * the shown position lies between two lines, the chat is drawn from the lower one, one line more than a page, moved
 * down by the fraction and clipped to the chat's area (the game's own scissor, which ImmediatelyFast's HUD batching
 * draws through); the game's scroll position is put back right after. Only {@code @Inject}s, so Chat Heads', Quark's,
 * Spiffy HUD's and ImmediatelyFast's hooks on the same methods stay as they are.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentSmoothScrollMixin {
    @Shadow
    private int chatScrollbarPos;
    @Shadow
    @Final
    private List<GuiMessage.Line> trimmedMessages;

    @Shadow
    public abstract double getScale();

    @Shadow
    public abstract int getLinesPerPage();

    @Shadow
    private int getLineHeight() {
        throw new AssertionError();
    }

    @Shadow
    private boolean isChatFocused() {
        throw new AssertionError();
    }

    @Unique
    private boolean camafy$extraLine;
    @Unique
    private boolean camafy$clipped;
    @Unique
    private int camafy$savedPos;
    @Unique
    private boolean camafy$adding;
    @Unique
    private int camafy$posBeforeScroll;

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V", at = @At("HEAD"))
    private void camafy$glideStart(GuiGraphics g, int tickCount, int mouseX, int mouseY, CallbackInfo ci) {
        camafy$clipped = false;
        camafy$extraLine = false;
        if (!ChatView.smoothScroll()) return;
        int target = chatScrollbarPos;
        if (!isChatFocused()) {
            ChatView.snap(target);
            return;
        }
        int lines = getLinesPerPage();
        double max = Math.max(0, trimmedMessages.size() - lines);
        double shown = Mth.clamp(ChatView.step(target), 0, max);
        int base = Mth.floor(shown);
        double frac = shown - base;
        if (base == target && frac < 1e-3) return;
        float scale = (float) getScale();
        int lineHeight = getLineHeight();
        int bottom = Math.round(Mth.floor((g.guiHeight() - 40) / scale) * scale);
        int top = bottom - Mth.ceil(lines * lineHeight * scale);
        camafy$savedPos = target;
        chatScrollbarPos = base;
        camafy$extraLine = frac > 1e-3;
        // the cut follows the pose the chat is drawn in (Forge's chat overlay event and HUD mods may move the chat)
        org.joml.Matrix4f m = g.pose().last().pose();
        float y1 = m.transform(new org.joml.Vector4f(0f, top, 0f, 1f)).y;
        float y2 = m.transform(new org.joml.Vector4f(0f, bottom, 0f, 1f)).y;
        g.enableScissor(0, Math.max(0, Math.round(Math.min(y1, y2))), g.guiWidth(), Math.round(Math.max(y1, y2)));
        g.pose().pushPose();
        g.pose().translate(0f, (float) (frac * lineHeight * scale), 0f);
        camafy$clipped = true;
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;III)V", at = @At("RETURN"))
    private void camafy$glideEnd(GuiGraphics g, int tickCount, int mouseX, int mouseY, CallbackInfo ci) {
        camafy$extraLine = false;
        if (!camafy$clipped) return;
        camafy$clipped = false;
        g.pose().popPose();
        g.disableScissor();
        chatScrollbarPos = camafy$savedPos;
    }

    @Inject(method = "getLinesPerPage()I", at = @At("RETURN"), cancellable = true)
    private void camafy$oneMoreLine(CallbackInfoReturnable<Integer> cir) {
        if (camafy$extraLine) cir.setReturnValue(cir.getReturnValueI() + 1);
    }

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V", at = @At("HEAD"))
    private void camafy$addingStart(CallbackInfo ci) {
        camafy$adding = true;
    }

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V", at = @At("RETURN"))
    private void camafy$addingEnd(CallbackInfo ci) {
        camafy$adding = false;
    }

    @Inject(method = "scrollChat(I)V", at = @At("HEAD"))
    private void camafy$scrollStart(int lines, CallbackInfo ci) {
        camafy$posBeforeScroll = chatScrollbarPos;
    }

    @Inject(method = "scrollChat(I)V", at = @At("RETURN"))
    private void camafy$scrollEnd(int lines, CallbackInfo ci) {
        // a line came in while the player had scrolled up: the game keeps the view still, and so does the glide
        if (camafy$adding) ChatView.shift(chatScrollbarPos - camafy$posBeforeScroll);
    }

    @Inject(method = "resetChatScroll()V", at = @At("RETURN"))
    private void camafy$reset(CallbackInfo ci) {
        ChatView.snap(0);
    }

    @Inject(method = "clearMessages(Z)V", at = @At("RETURN"))
    private void camafy$cleared(boolean history, CallbackInfo ci) {
        ChatView.snap(0);
    }
}
