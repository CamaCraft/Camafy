package net.camacraft.camafy.mixin.fantasy;

import net.camacraft.camafy.compat.fantasy.FantasyWorlds;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Nucleoid Fantasy's world manager (bundled by Multiworld): Forge's ticked worlds refreshed when it has added or deleted
 * a world, its level load event once it has added one and its unload event before it deletes one ({@link FantasyWorlds},
 * {@code worlds.fantasyWorldsTick}, {@code worlds.fantasyWorldEvents}). Plain Mixin, by name
 * ({@code @Pseudo}: Fantasy isn't needed to compile Camafy), each injection optional, applied only when a mod file
 * carries Fantasy ({@code CamafyMixinPlugin}). The handlers take no target arguments where those are Fantasy's types.
 */
@Pseudo
@Mixin(targets = "xyz.nucleoid.fantasy.RuntimeWorldManager", remap = false)
public abstract class FantasyWorldEventsMixin {

    @Inject(method = "add", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$loaded(CallbackInfoReturnable<Object> cir) {
        if (cir.getReturnValue() instanceof ServerLevel level) FantasyWorlds.added(level);
    }

    @Inject(method = "delete", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$unloading(ServerLevel level, CallbackInfo ci) {
        FantasyWorlds.deleting(level);
    }

    @Inject(method = "delete", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$deleted(ServerLevel level, CallbackInfo ci) {
        FantasyWorlds.deleted(level);
    }
}
