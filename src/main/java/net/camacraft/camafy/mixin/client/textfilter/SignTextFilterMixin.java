package net.camacraft.camafy.mixin.client.textfilter;

import net.camacraft.camafy.client.textfilter.ClientTextFilter;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Function;

/**
 * The client's text filter (0.1.143) on signs: a sign's lines are laid out once ({@code Font.split}, where they are
 * filtered) and kept on the sign's text until it changes, so a change of the lists or the mode would leave the signs
 * in view as they were. Here the kept lines are dropped once per change of the filter's generation (an int compare
 * per sign per frame), and the renderer lays them out again. Client only.
 */
@Mixin(SignText.class)
public abstract class SignTextFilterMixin {
    @Shadow
    @Nullable
    private FormattedCharSequence[] renderMessages;
    @Unique
    private int camafy$gen = -1;

    @Inject(method = "getRenderMessages", at = @At("HEAD"))
    private void camafy$refresh(boolean filtered, Function<Component, FormattedCharSequence> layout,
                                 CallbackInfoReturnable<FormattedCharSequence[]> cir) {
        int gen = ClientTextFilter.generation();
        if (camafy$gen != gen) {
            camafy$gen = gen;
            renderMessages = null;
        }
    }
}
