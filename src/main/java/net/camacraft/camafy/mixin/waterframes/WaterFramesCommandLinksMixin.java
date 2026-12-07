package net.camacraft.camafy.mixin.waterframes;

import net.camacraft.camafy.compat.waterframes.WaterFramesLinks;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code waterframes_links} (0.1.144): {@code /waterframes edit <pos> url <url>} ({@code WaterFramesCommand.setUrl})
 * refuses a new link that isn't on Camafy's list unless whoever runs it may save any link ({@link WaterFramesLinks}).
 * The command already asks for level 3, so this holds only where a server owner raised the permission's level. Plain
 * Mixin, by name ({@code @Pseudo}); applied only with WaterFrames 3 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "me.srrapero720.waterframes.common.commands.WaterFramesCommand", remap = false)
public abstract class WaterFramesCommandLinksMixin {

    @Inject(method = "setUrl(Lme/srrapero720/waterframes/common/block/entity/DisplayTile;Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)I",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$refuseLink(@Coerce Object tile, CommandSourceStack source, String url, CallbackInfoReturnable<Integer> cir) {
        if (WaterFramesLinks.refusesCommand(tile, source, url)) cir.setReturnValue(2);
    }
}
