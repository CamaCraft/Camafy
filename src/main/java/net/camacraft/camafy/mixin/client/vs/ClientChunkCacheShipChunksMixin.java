package net.camacraft.camafy.mixin.client.vs;

import net.camacraft.camafy.client.vs.ShipChunkLookups;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Valkyrien Skies 2.4.11's client ship chunk lookups ({@link ShipChunkLookups}): once a client chunk cache is built,
 * with VS's map in it, the map is wrapped so a world chunk's lookup skips it. VS 2.4.11 only (CamafyMixinPlugin).
 */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheShipChunksMixin {

    @Inject(method = "<init>", at = @At("RETURN"))
    private void camafy$fastShipChunkLookups(ClientLevel level, int viewDistance, CallbackInfo ci) {
        ShipChunkLookups.install((ClientChunkCache) (Object) this);
    }
}
