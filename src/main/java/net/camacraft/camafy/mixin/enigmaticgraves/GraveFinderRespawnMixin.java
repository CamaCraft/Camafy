package net.camacraft.camafy.mixin.enigmaticgraves;

import net.camacraft.camafy.compat.enigmaticgraves.GraveFinders;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Enigmatic Graves gives its grave finder only after a death that made a grave (0.1.143, patch
 * {@code grave_finder_new_graves}; why in {@link GraveFinders}): the head of its respawn handler
 * {@code CommonEvents.spawnGraveFinder}. Plain Mixin, by name ({@code @Pseudo}); {@code require = 0}, so a version
 * without the handler leaves it out.
 */
@Pseudo
@Mixin(targets = "dev.quarris.enigmaticgraves.setup.CommonEvents", remap = false)
public abstract class GraveFinderRespawnMixin {
    @Inject(method = "spawnGraveFinder(Lnet/minecraftforge/event/entity/player/PlayerEvent$PlayerRespawnEvent;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$onlyForNewGrave(PlayerEvent.PlayerRespawnEvent event, CallbackInfo ci) {
        if (GraveFinders.withhold(event)) ci.cancel();
    }
}
