package net.camacraft.camafy.mixin.textfilter;

import net.camacraft.camafy.chat.TextFilterHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Open Parties and Claims' player config options set from a player (config screen, commands, CamaCraft Frontiers'
 * rename): a text value (the party's name, the claims' names) goes through the filter. Patch {@code text_filters};
 * idle without OpenPAC.
 */
@Pseudo
@Mixin(targets = "xaero.pac.common.server.player.config.PlayerConfig", remap = false)
public abstract class OpacPlayerConfigTextMixin {
    @ModifyVariable(method = "tryToSet", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private Object camafy$filterText(Object value) {
        return value instanceof String s ? TextFilterHooks.orStars(s) : value;
    }
}
