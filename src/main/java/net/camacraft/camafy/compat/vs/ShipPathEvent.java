package net.camacraft.camafy.compat.vs;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Event;

/**
 * A ship on a {@link ShipPaths path} reached a node (posted on the Forge bus, server thread). {@code finished} is set
 * for the last node of a {@code ONCE} path, after which the ship holds there. Since 0.1.82.
 */
public class ShipPathEvent extends Event {
    private final String path;
    private final long shipId;
    private final ResourceKey<Level> dimension;
    private final int node;
    private final boolean finished;

    public ShipPathEvent(String path, long shipId, ResourceKey<Level> dimension, int node, boolean finished) {
        this.path = path;
        this.shipId = shipId;
        this.dimension = dimension;
        this.node = node;
        this.finished = finished;
    }

    public String path() {
        return path;
    }

    public long shipId() {
        return shipId;
    }

    public ResourceKey<Level> dimension() {
        return dimension;
    }

    /** The node reached, 0 for the first. */
    public int node() {
        return node;
    }

    public boolean finished() {
        return finished;
    }
}
