package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.camacraft.camafy.util.log.LogOnce;
import net.camacraft.camafy.weather.CellProfile;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Wind;
import net.camacraft.camafy.weather.WindEffects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Weather acting on entities: the types' entity effects (server) and Camafy's wind push (both sides). */
public final class WeatherEffects {
    private WeatherEffects() {}

    static void tickServer(ServerLevel level, LevelWeather lw) {
        if (lw.isEmpty()) return;
        entityEffects(level, lw);
        windPush(level, lw.cells(), false);
    }

    // ---- entity effects -----------------------------------------------------------------------

    private record Best(CellImpl cell, float intensity) {}

    private static void entityEffects(ServerLevel level, LevelWeather lw) {
        Map<WeatherType, List<CellImpl>> byType = null;
        for (CellImpl c : lw.cells) {
            if (c.removed || c.fade <= 0.0F || c.type.entityHooks().isEmpty()) continue;
            if (byType == null) byType = new IdentityHashMap<>();
            byType.computeIfAbsent(c.type, t -> new ArrayList<>()).add(c);
        }
        if (byType == null) return;
        long time = level.getGameTime();
        for (Map.Entry<WeatherType, List<CellImpl>> e : byType.entrySet()) {
            WeatherType type = e.getKey();
            // Types with the same interval run on different ticks.
            int salt = type.id().hashCode() & 0xFFFF;
            for (WeatherType.EntityHook<?> hook : type.entityHooks()) {
                if (Math.floorMod(time + salt, hook.interval()) != 0) continue;
                runHook(level, type, hook, e.getValue());
            }
        }
    }

    private static <E extends Entity> void runHook(ServerLevel level, WeatherType type, WeatherType.EntityHook<E> hook, List<CellImpl> cells) {
        Map<E, Best> best = new IdentityHashMap<>();
        for (CellImpl c : cells) {
            for (E entity : level.getEntitiesOfClass(hook.entityClass(), box(level, c))) {
                if (!entity.isAlive()) continue;
                float i = c.intensityAt(entity.getX(), entity.getY(), entity.getZ());
                if (i <= 0.0F) continue;
                Best b = best.get(entity);
                if (b == null || i > b.intensity) best.put(entity, new Best(c, i));
            }
        }
        for (Map.Entry<E, Best> e : best.entrySet()) {
            try {
                hook.effect().apply(level, e.getKey(), e.getValue().cell, e.getValue().intensity);
            } catch (RuntimeException ex) {
                LogOnce.error(Camafy.LOGGER, "weather-effect:" + type.id(), "Weather type {}'s entity effect failed; it keeps running, only this is logged once", type.id(), ex);
            }
        }
    }

    /** The box around a cell, clipped to its heights and (loosely) to the build height. */
    public static AABB box(Level level, WeatherCell c) {
        CellProfile p = c.profile();
        double minY = Math.max(p.minY(), level.getMinBuildHeight() - 64.0);
        double maxY = Math.min((double) p.maxY() + 1.0, level.getMaxBuildHeight() + 64.0);
        double r = c.radius();
        return new AABB(c.x() - r, minY, c.z() - r, c.x() + r, maxY, c.z() + r);
    }

    // ---- wind push ----------------------------------------------------------------------------

    /**
     * Pushes the entities inside cells whose type has {@link WindEffects}, each once, by the
     * strongest cell: velocity += wind (blocks per tick) × coefficient × intensity. Runs at the end of
     * the server's level tick and at the end of the client's tick, each for the entities it simulates.
     */
    public static void windPush(Level level, List<? extends WeatherCell> cells, boolean client) {
        Map<Entity, float[]> best = null;
        for (WeatherCell c : cells) {
            WeatherType t = c.type();
            if (t == null || c.fade() <= 0.0F) continue;
            WindEffects fx = t.windEffects();
            if (!fx.any()) continue;
            for (Entity e : level.getEntities((Entity) null, box(level, c), e -> true)) {
                float k = coefficient(fx, e, client);
                if (k <= 0.0F) continue;
                float i = c.intensityAt(e.getX(), e.getY(), e.getZ());
                if (i <= 0.0F) continue;
                if (best == null) best = new IdentityHashMap<>();
                float[] v = best.computeIfAbsent(e, x -> new float[1]);
                v[0] = Math.max(v[0], k * i);
            }
        }
        if (best == null) return;
        for (Map.Entry<Entity, float[]> e : best.entrySet()) {
            Entity entity = e.getKey();
            Vec3 w = Wind.at(level, entity.getX(), entity.getY(), entity.getZ());
            double s = e.getValue()[0] / 20.0;
            double dy = entity instanceof Projectile ? w.y * s : 0.0;
            if (w.x == 0 && w.z == 0 && dy == 0) continue;
            entity.setDeltaMovement(entity.getDeltaMovement().add(w.x * s, dy, w.z * s));
        }
    }

    private static float coefficient(WindEffects fx, Entity e, boolean client) {
        if (e.isSpectator() || e.isRemoved()) return 0.0F;
        if (PhysicsOwnership.any() && PhysicsOwnership.claimed(e, PhysicsAspect.MOTION)) return 0.0F;
        if (e instanceof Projectile) return fx.projectiles();
        if (e instanceof ItemEntity) return fx.items();
        if (e instanceof Player p) {
            // Players move themselves: only the local player's own client pushes them.
            return client && p.isLocalPlayer() && !p.getAbilities().flying ? fx.players() : 0.0F;
        }
        if (e instanceof Boat) return e.isControlledByLocalInstance() ? fx.boats() : 0.0F;
        if (e instanceof LivingEntity && !(e instanceof ArmorStand)) return e.isControlledByLocalInstance() ? fx.mobs() : 0.0F;
        return 0.0F;
    }
}
