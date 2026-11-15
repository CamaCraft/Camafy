package net.camacraft.camafy.mixin.client.heracles;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Heracles' "Discover Quests! Press [U] to open" toast is off on a fresh install (0.1.99; switch
 * {@code -Dcamafy.heraclesTutorialOff=false}). Heracles keeps the choice in {@code heracles_options.json} in the game
 * folder ({@code showTutorial}, true until the player first opens the quest book) and writes that file with its
 * defaults when there is none. When the file is not there yet, the default is turned off before Heracles writes it;
 * a file that exists is left exactly as it is, so a player who wants the hint back sets {@code "showTutorial": true}
 * there. The quest book itself and its key are unchanged. Plain Mixin, by name ({@code @Pseudo}), client only, applied
 * only with Heracles ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "earth.terrarium.heracles.client.handlers.DisplayConfig", remap = false)
public abstract class HeraclesTutorialDefaultMixin {

    @Shadow(remap = false)
    public static boolean showTutorial;

    @Inject(method = "load(Ljava/nio/file/Path;)V", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$tutorialOffByDefault(Path folder, CallbackInfo ci) {
        if (folder != null && !Files.exists(folder.resolve("heracles_options.json"))) showTutorial = false;
    }
}
