package net.camacraft.camafy.mixin.client.embeddium;

import net.camacraft.camafy.client.vs.ShipRegionBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Patch {@code ship_graphics_memory}: the two buffers of a ship's region start small ({@link ShipRegionBuffers}). */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion$DeviceResources", remap = false)
public abstract class EmbeddiumShipRegionBuffersMixin {
    @ModifyArg(method = "<init>", index = 1, require = 0, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lme/jellysquid/mods/sodium/client/gl/arena/GlBufferArena;<init>(Lme/jellysquid/mods/sodium/client/gl/device/CommandList;IILme/jellysquid/mods/sodium/client/gl/arena/staging/StagingBuffer;)V"))
    private int camafy$smallForAShip(int capacity) {
        return ShipRegionBuffers.capacity(capacity);
    }
}
