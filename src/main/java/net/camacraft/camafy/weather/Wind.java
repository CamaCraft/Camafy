package net.camacraft.camafy.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.camacraft.camafy.util.math.Units;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.camacraft.camafy.weather.impl.WeatherSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * The wind field: a dimension's base wind (from the registered {@link WindProvider}, calm without
 * one) plus what each weather cell adds there ({@link WeatherType.Builder#wind}). Same answer on
 * the client and the server, cheap (one index lookup), in metres (blocks) per second.
 * <pre>{@code
 * Vec3 wind = Wind.at(level, arrow.position());                  // m/s
 * arrow.setDeltaMovement(arrow.getDeltaMovement().add(Wind.perTick(wind).scale(0.01)));
 * }</pre>
 * For projectiles, items, boats and players inside a cell, a type can also let Camafy apply it
 * ({@link WindEffects}).
 */
public final class Wind {
    private static volatile WindProvider base = WindProvider.CALM;

    private Wind() {}

    /** Sets the base wind for every dimension (the weather mod's job; last one wins). */
    public static void setBaseProvider(WindProvider provider) {
        base = Objects.requireNonNull(provider, "provider");
    }

    public static WindProvider baseProvider() {
        return base;
    }

    /** The base wind alone, m/s. */
    public static Vec3 base(Level level, double x, double y, double z) {
        WindProvider p = base;
        if (p == WindProvider.CALM) return Vec3.ZERO;
        try {
            Vec3 v = p.at(level, x, y, z);
            return v == null ? Vec3.ZERO : v;
        } catch (RuntimeException e) {
            LogOnce.error(Camafy.LOGGER, "wind-provider", "The base wind provider failed; calm is used for this query, only this is logged once", e);
            return Vec3.ZERO;
        }
    }

    /** The wind at a point: base plus every cell's contribution, m/s. */
    public static Vec3 at(Level level, double x, double y, double z) {
        Vec3 w = base(level, x, y, z);
        WeatherSource src = WeatherHooks.source(level);
        if (src == null || src.isEmpty()) return w;
        for (WeatherCell cell : src.candidates(x, z)) {
            WeatherType type = cell.type();
            if (type == null || type.wind() == null) continue;
            float i = cell.intensityAt(x, y, z);
            if (i <= 0.0F) continue;
            try {
                Vec3 add = type.wind().at(cell, x, y, z, i);
                if (add != null) w = w.add(add);
            } catch (RuntimeException e) {
                LogOnce.error(Camafy.LOGGER, "cell-wind:" + type.id(), "Weather type {}'s wind failed; it is left out, only this is logged once", type.id(), e);
            }
        }
        return w;
    }

    public static Vec3 at(Level level, Vec3 pos) {
        return at(level, pos.x, pos.y, pos.z);
    }

    public static Vec3 at(Level level, BlockPos pos) {
        return at(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** A wind in m/s as blocks per tick (what {@code setDeltaMovement} takes). */
    public static Vec3 perTick(Vec3 metresPerSecond) {
        return metresPerSecond.scale(1.0 / Units.TICKS_PER_SECOND);
    }
}
