package net.camacraft.camafy.mixin.goprone;

import net.camacraft.camafy.compat.goprone.ProneRules;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A player a host refuses Go Prone's prone stands instead of lying down ({@link ProneRules}): Go Prone 3.1's
 * {@code PlayerProneData.setProne(boolean)} is asked to lie down by the client's key and by the server's packet
 * handler, and both sides keep the player standing while the refusal holds, so their poses agree. Plain Mixin, by name
 * ({@code @Pseudo}: nothing here needs Go Prone to build or to be installed), optional; applied only with Go Prone and
 * not with {@code -Dcamafy.goProneRules=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "alpvax.mc.goprone.PlayerProneData", remap = false)
public abstract class PlayerProneDataMatchMixin {

    @Shadow(remap = false)
    Player player;

    @ModifyVariable(method = "setProne(Z)V", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private boolean camafy$standWhileRefused(boolean prone) {
        return prone && !ProneRules.refused(player);
    }
}
