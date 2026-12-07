package net.camacraft.camafy.mixin.waterframes;

import net.camacraft.camafy.compat.waterframes.WaterFramesLinks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code waterframes_links} (0.1.144): as WaterFrames 3's server opens a display's screen for a player
 * ({@code DisplayNetwork.openScreen}: the block used, or a bound remote), the player's client gets Camafy's link rules
 * first, so its URL box can mark a link the server would refuse ({@link WaterFramesLinks#beforeScreen}). Plain Mixin,
 * by name ({@code @Pseudo}); applied only with WaterFrames 3 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "me.srrapero720.waterframes.common.network.DisplayNetwork", remap = false)
public abstract class DisplayNetworkLinksMixin {

    @Inject(method = "openScreen(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Z)V",
            at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$sendRules(ServerPlayer player, BlockPos pos, boolean remote, CallbackInfo ci) {
        WaterFramesLinks.beforeScreen(player);
    }
}
