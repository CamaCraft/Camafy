package net.camacraft.camafy.mixin.fantasy;

import net.camacraft.camafy.compat.fantasy.FantasyWorlds;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Multiworld reopening a world of its list at start ({@code CreateCommand.reinit_world_from_config}): only in a save that has
 * it ({@link FantasyWorlds#leaveClosedInThisSave}, {@code worlds.multiworldListPerSave}). Plain Mixin, by name, optional;
 * applied where Nucleoid's Fantasy is (Multiworld bundles it).
 */
@Pseudo
@Mixin(targets = "me.isaiah.multiworld.command.CreateCommand", remap = false)
public abstract class MultiworldReopenPerSaveMixin {

    @Inject(method = "reinit_world_from_config(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)V", at = @At("HEAD"),
            cancellable = true, remap = false, require = 0)
    private static void camafy$onlyThisSavesWorlds(MinecraftServer server, String id, CallbackInfo ci) {
        if (FantasyWorlds.leaveClosedInThisSave(server, id)) ci.cancel();
    }
}
