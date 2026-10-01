package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.Influences;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The client's copy of each dimension's influence sources, as last sent by the server. Plain data
 * (no client classes), so the packet handler can fill it from common code. The list for a
 * dimension is replaced whole on every packet; a dimension the server never mentioned reads as
 * empty, and so does everything after {@link #clear} (leaving a server).
 */
public final class ClientInfluences {
    private static final Map<ResourceLocation, List<Influences.Source>> BY_DIMENSION = new ConcurrentHashMap<>();

    private ClientInfluences() {}

    public static List<Influences.Source> sources(ResourceLocation dimension) {
        return BY_DIMENSION.getOrDefault(dimension, List.of());
    }

    public static void accept(ResourceLocation dimension, List<Influences.Source> sources) {
        BY_DIMENSION.put(dimension, List.copyOf(sources));
    }

    public static void clear() {
        BY_DIMENSION.clear();
    }
}
