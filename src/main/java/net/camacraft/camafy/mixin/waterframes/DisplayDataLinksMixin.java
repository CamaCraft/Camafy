package net.camacraft.camafy.mixin.waterframes;

import net.camacraft.camafy.compat.waterframes.WaterFramesLinks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code waterframes_links} (0.1.144): WaterFrames 3's server takes a display's settings
 * ({@code DisplayData.sync}, the link among them) and its playlist ({@code DisplayData.syncList}) from a player's
 * packet after its own reach and interaction checks; a new link that isn't on Camafy's list refuses the packet here
 * ({@link WaterFramesLinks}). Plain Mixin, by name ({@code @Pseudo}), the display taken as an {@code Object}; applied
 * only with WaterFrames 3 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "me.srrapero720.waterframes.common.block.data.DisplayData", remap = false)
public abstract class DisplayDataLinksMixin {

    @Inject(method = "sync(Lme/srrapero720/waterframes/common/block/entity/DisplayTile;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/nbt/CompoundTag;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$refuseLink(@Coerce Object tile, Player player, CompoundTag nbt, CallbackInfo ci) {
        if (WaterFramesLinks.refusesSync(tile, player, nbt)) ci.cancel();
    }

    @Inject(method = "syncList(Lme/srrapero720/waterframes/common/block/entity/DisplayTile;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/nbt/CompoundTag;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$refusePlaylistLink(@Coerce Object tile, Player player, CompoundTag nbt, CallbackInfo ci) {
        if (WaterFramesLinks.refusesList(tile, player, nbt)) ci.cancel();
    }
}
