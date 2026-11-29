package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.client.vs.ShipSkyLight;
import org.valkyrienskies.mod.common.hooks.VSGameEvents;

import java.util.function.Consumer;

/**
 * Valkyrien Skies 2.4.11's events around each ship's draw of its chunk sections, one layer at a time: Embeddium's path
 * ({@code renderShipSodium} before {@code ChunkRenderer.render} with the ship's own camera, {@code postRenderShipSodium}
 * after) and the game's own ({@code renderShip}, {@code postRenderShip} round its copy of {@code renderChunkLayer}). Patch
 * {@code ship_sky_light} ({@link ShipSkyLight}): the lightmap the draw samples is the ship's copy in between. Client only.
 */
public final class ShipRenderEvents {
    private ShipRenderEvents() {}

    public static void install() {
        VSGameEvents events = VSGameEvents.INSTANCE;
        events.getRenderShipSodium().on((Consumer<VSGameEvents.ShipRenderEventSodium>) e -> ShipSkyLight.beginShip(e.getShip().getId()));
        events.getPostRenderShipSodium().on((Consumer<VSGameEvents.ShipRenderEventSodium>) e -> ShipSkyLight.endShip());
        events.getRenderShip().on((Consumer<VSGameEvents.ShipRenderEvent>) e -> ShipSkyLight.beginShip(e.getShip().getId()));
        events.getPostRenderShip().on((Consumer<VSGameEvents.ShipRenderEvent>) e -> ShipSkyLight.endShip());
    }
}
