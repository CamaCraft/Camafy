package net.camacraft.camafy.mixin.doorcopies;

import net.camacraft.camafy.compat.dimdoors.DoorCopies;
import net.minecraftforge.registries.GameData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks Forge's round of register events for {@link DoorCopies}: a registry closes at other times too. */
@Mixin(value = GameData.class, remap = false)
public class GameDataRegisterRoundMixin {
    @Inject(method = "postRegisterEvents", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$roundBegins(CallbackInfo ci) {
        DoorCopies.registering(true);
    }

    @Inject(method = "postRegisterEvents", at = @At("RETURN"), remap = false, require = 0)
    private static void camafy$roundEnds(CallbackInfo ci) {
        DoorCopies.registering(false);
    }
}
