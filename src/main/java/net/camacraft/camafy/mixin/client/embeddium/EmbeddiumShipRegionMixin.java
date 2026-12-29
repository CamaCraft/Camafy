package net.camacraft.camafy.mixin.client.embeddium;

import net.camacraft.camafy.client.vs.ShipRegionBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Patch {@code ship_graphics_memory}: tells {@link ShipRegionBuffers} which region gets its buffers. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion", remap = false)
public abstract class EmbeddiumShipRegionMixin {
    @Shadow(remap = false)
    public abstract int getChunkX();

    @Shadow(remap = false)
    public abstract int getChunkZ();

    @Inject(method = "createResources", at = @At("HEAD"), require = 0, remap = false)
    private void camafy$makingBuffers(CallbackInfoReturnable<?> cir) {
        ShipRegionBuffers.making(getChunkX(), getChunkZ());
    }

    @Inject(method = "createResources", at = @At("RETURN"), require = 0, remap = false)
    private void camafy$madeBuffers(CallbackInfoReturnable<?> cir) {
        ShipRegionBuffers.made();
    }
}
