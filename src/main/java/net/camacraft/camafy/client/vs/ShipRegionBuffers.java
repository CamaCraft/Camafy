package net.camacraft.camafy.client.vs;

import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * How much graphics memory Embeddium sets aside for a ship (0.1.170, patch {@code ship_graphics_memory}).
 *
 * <p>Embeddium keeps the meshes of a region, eight by four by eight chunk sections, in two buffers. It makes both with the
 * region's first mesh, with room for 193,536 vertices and 145,152 indices: 4.5 to 6 MB. The land fills them. A ship has
 * regions of its own in the shipyard, up to eight since Valkyrien Skies puts a ship's middle where regions meet, and a small
 * ship needs a few kilobytes: 128 ships of nine blocks took 1 GB of graphics memory, and as much again and more beside it.
 *
 * <p>A region in the shipyard starts with a thirty-second of that. A buffer that is full grows by half, as all of
 * Embeddium's do, so a large ship ends up with what it needs. The land's regions stay as they are. Hooks:
 * {@code mixin.client.embeddium.EmbeddiumShipRegionMixin} and {@code EmbeddiumShipRegionBuffersMixin};
 * {@code -Dcamafy.shipGraphicsMemory=false} keeps them out.
 */
public final class ShipRegionBuffers {
    private static final int PART = 32;
    /** Whether the region whose buffers are being made is in the shipyard. Render thread only. */
    private static boolean ship;

    private ShipRegionBuffers() {
    }

    /** Embeddium is about to make this region's buffers, if it has none yet. */
    public static void making(int chunkX, int chunkZ) {
        ClientLevel level = Minecraft.getInstance().level;
        ship = level != null && Ships.chunkInShipyard(level, chunkX, chunkZ);
    }

    public static void made() {
        ship = false;
    }

    /** How many vertices or indices a buffer starts with, where Embeddium wants room for {@code wanted}. */
    public static int capacity(int wanted) {
        return ship ? Math.max(1, wanted / PART) : wanted;
    }
}
