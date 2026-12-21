package net.camacraft.camafy.mixin.client.jei;

import net.camacraft.camafy.client.compat.jei.JeiNetworkFolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;
import java.util.Optional;

/**
 * JEI's folder for a multiplayer server is that of the server list's entry the player joined by
 * ({@link JeiNetworkFolder}, patch {@code jei_network_folder}, 0.1.158). By name ({@code @Pseudo}: JEI's internals are
 * not compiled against) and plain Mixin; optional, so a JEI build without the method stays as shipped. JEI 15 only
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "mezz.jei.common.util.ServerConfigPathUtil", remap = false)
public abstract class ServerConfigPathNetworkMixin {
    @Inject(method = "getWorldPath", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$folderOfTheEntryJoined(Path basePath, CallbackInfoReturnable<Optional<Path>> cir) {
        Optional<Path> folder = JeiNetworkFolder.folder(basePath);
        if (folder != null) cir.setReturnValue(folder);
    }
}
