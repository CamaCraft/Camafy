package net.camacraft.camafy.weather;

import net.minecraft.network.FriendlyByteBuf;

/**
 * The part of a weather type that vanilla's own weather code sees: how much it rains and thunders
 * under a cell, what falls, how dark the sky gets, and how the cell layers over the background
 * and over other cells. It travels with every synced cell, so a client draws vanilla-looking rain,
 * darkening and shader-pack wetness for a cell even if the weather mod is only on the server.
 *
 * @param rain            the rain level the cell drives at full intensity, 0 to 1 (vanilla rain is 1).
 *                        Above 0.2 it counts as rain: {@code isRaining}, {@code isRainingAt}, crops,
 *                        fire, fishing, mobs, snow layers.
 * @param thunder         the thunder level at full intensity, 0 to 1 (a vanilla thunderstorm is 1).
 *                        As in vanilla it only counts together with rain: thundering means
 *                        {@code thunder × rain > 0.9}.
 * @param skyDarkening    how much the sky, fog, clouds and light darken, in vanilla units: 0 none (rain
 *                        on a sunny day), 1 like rain, 2 like a thunderstorm.
 * @param precipitation   what falls where it rains.
 * @param replacesBackground whether the cell's rain and thunder replace the background weather
 *                        (a heatwave stops the rain; blended by intensity at the edge) rather than
 *                        adding to it (fog or wind on top of whatever falls).
 * @param priority        overlapping cells are layered in ascending priority, so the highest
 *                        priority wins where it is at full intensity.
 * @param minY            the lowest block the cell covers (inclusive).
 * @param maxY            the highest block the cell covers (inclusive).
 * @param fadeInPerTick   how fast a new cell's envelope rises, per tick (1 / fade-in ticks).
 * @param fadeOutPerTick  how fast an ending cell's envelope falls, per tick.
 */
public record CellProfile(float rain, float thunder, float skyDarkening, Precipitation precipitation,
                          boolean replacesBackground, int priority, int minY, int maxY,
                          float fadeInPerTick, float fadeOutPerTick) {

    /** Whether the cell has a say in rain, thunder or what falls where it is. */
    public boolean affectsPrecipitation() {
        return replacesBackground || rain > 0 || thunder > 0;
    }

    /** Whether the cell covers every height. */
    public boolean fullHeight() {
        return minY == Integer.MIN_VALUE && maxY == Integer.MAX_VALUE;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeFloat(rain);
        buf.writeFloat(thunder);
        buf.writeFloat(skyDarkening);
        buf.writeByte(precipitation.ordinal());
        buf.writeBoolean(replacesBackground);
        buf.writeVarInt(priority);
        buf.writeInt(minY);
        buf.writeInt(maxY);
        buf.writeFloat(fadeInPerTick);
        buf.writeFloat(fadeOutPerTick);
    }

    public static CellProfile read(FriendlyByteBuf buf) {
        float rain = buf.readFloat();
        float thunder = buf.readFloat();
        float dark = buf.readFloat();
        int p = buf.readByte();
        Precipitation[] kinds = Precipitation.values();
        Precipitation precipitation = p >= 0 && p < kinds.length ? kinds[p] : Precipitation.BIOME;
        boolean replaces = buf.readBoolean();
        int priority = buf.readVarInt();
        int minY = buf.readInt();
        int maxY = buf.readInt();
        return new CellProfile(rain, thunder, dark, precipitation, replaces, priority, minY, maxY, buf.readFloat(), buf.readFloat());
    }
}
