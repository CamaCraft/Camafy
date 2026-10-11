package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.thirst.Thirst;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Thirst Was Taken 1.4's rain drinking: {@code PlayerThirst.tick} gives a player looking straight up a sip of rain
 * water whenever {@code level.isRainingAt} answers true above them. The question goes to {@link Thirst#rainSip},
 * which answers the same but lets a weather type with a rain drink of its own (acid rain) decide what the sip is.
 * Applied only with Thirst Was Taken installed ({@code CamafyMixinPlugin}); without the call (another release)
 * it stands down and Thirst drinks every rain as water.
 */
@Pseudo
@Mixin(targets = "dev.ghen.thirst.content.thirst.PlayerThirst", remap = false)
public abstract class PlayerThirstRainMixin {
    @Redirect(method = "tick(Lnet/minecraft/world/entity/player/Player;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isRainingAt(Lnet/minecraft/core/BlockPos;)Z", remap = true),
            require = 0)
    private boolean camafy$rainSip(Level level, BlockPos pos, Player player) {
        return Thirst.rainSip(level, pos, player);
    }
}
