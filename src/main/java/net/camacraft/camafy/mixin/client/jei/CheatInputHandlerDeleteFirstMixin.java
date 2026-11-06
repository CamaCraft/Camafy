package net.camacraft.camafy.mixin.client.jei;

import net.camacraft.camafy.client.compat.jei.JeiDeleteClick;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * JEI 15's cheat handler stands down when JEI's own delete handler would act on the input (an item on the cursor, a
 * left click on an item of the list), so the router reaches the delete instead of giving the clicked item
 * ({@link JeiDeleteClick}). By name ({@code @Pseudo}: JEI's internals aren't compiled against, only its API) and plain
 * Mixin; JEI's {@code UserInput} and {@code IInternalKeyMappings} are taken as {@code Object} ({@code @Coerce}). Optional,
 * so a JEI build with another signature stays as shipped. Applied only to JEI 15 builds up to 15.62 (0.1.76,
 * {@code CamafyMixinPlugin}; {@code -Dcamafy.jeiDeleteClick=false} leaves it out).
 */
@Pseudo
@Mixin(targets = "mezz.jei.gui.input.handlers.CheatInputHandler", remap = false)
public abstract class CheatInputHandlerDeleteFirstMixin {
    @Inject(method = "handleUserInput", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$deleteBeforeGive(Screen screen, @Coerce Object input, @Coerce Object keyBindings,
                                         CallbackInfoReturnable<Optional<?>> cir) {
        if (JeiDeleteClick.deleteHandlerWouldAct(screen, input, keyBindings)) cir.setReturnValue(Optional.empty());
    }
}
