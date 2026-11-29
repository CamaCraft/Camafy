package net.camacraft.camafy.compat.smoothmovement;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;

/**
 * How many ticks' worth of movement Smooth Movement gave a body in this server tick (0.1.134; answered through
 * {@link net.camacraft.camafy.physics.TickStretch}).
 *
 * <p>Smooth Movement 3.x, on a server whose last tick took longer than its budget, moves a body further in each tick
 * so that it covers in real time the ground it would at the game's pace: a mob, an item, a falling block or an
 * experience orb by its factor ({@code ServerTime.slownessFactor}, 1 to 10), a minecart on rails up to that factor, a
 * projectile by ticking it again ({@code ServerTime.extraTicks} more times). Its velocity ({@code deltaMovement})
 * stays the body's real one; what it covered between two server ticks does not.
 *
 * <p>The numbers are put here once a server tick by {@link SmoothMovementTicks#afterTick} (patch
 * {@code smooth_movement_tick_rate}, the tail of the mod's own {@code ServerTime.onTick}, after Camafy has settled the
 * factor against {@code /tick}): {@link #of} reads static fields and never reflects, looks up or allocates. Without the
 * mod, with the patch off, or while the server keeps its pace, {@code active} is false and every answer is 1 after one
 * field read. The rules per kind mirror the mod's own server mixins (its 3.2 build): players, passengers, what a
 * player drives and a mob without AI are never moved further; each kind follows its own switch in the mod's config.
 * Server thread.
 */
public final class SmoothMovementStretch {
    // written once a server tick on the server thread, read there: plain fields
    private static boolean active;
    private static double factor = 1.0;
    private static int extra;
    private static boolean livingOn, itemOn, minecartOn, orbOn, fallingOn, projectileOn;

    private SmoothMovementStretch() {
    }

    /** This server tick's numbers (from {@link SmoothMovementTicks#afterTick}): the factor, the extra ticks and the mod's switches. */
    static void publish(double slowness, int extraTicks, boolean living, boolean item, boolean minecart, boolean orb,
                        boolean falling, boolean projectile) {
        factor = slowness > 1.0 && slowness < 64.0 ? slowness : 1.0;
        extra = Math.max(0, extraTicks);
        livingOn = living;
        itemOn = item;
        minecartOn = minecart;
        orbOn = orb;
        fallingOn = falling;
        projectileOn = projectile;
        active = factor > 1.0 || (extra > 0 && projectile);
    }

    /** No stretch from here on (the mod's numbers can't be read). */
    static void clear() {
        active = false;
        factor = 1.0;
        extra = 0;
    }

    /** Whether any body is stretched this server tick: false without the mod, with the patch off, or at the game's pace. */
    public static boolean active() {
        return active;
    }

    /** The ticks' worth of movement {@code entity} made in this server tick: 1 unless Smooth Movement stretched it. */
    public static double of(Entity entity) {
        if (!active || entity == null || entity.level().isClientSide) return 1.0;
        if (entity instanceof Player) return 1.0;
        if (entity instanceof Projectile) return projectileOn && extra > 0 ? 1.0 + extra : 1.0;
        if (factor <= 1.0) return 1.0;
        if (entity instanceof LivingEntity body) {
            if (!livingOn || body.isPassenger()) return 1.0;
            if (body.isVehicle() && body.getControllingPassenger() instanceof Player) return 1.0;
            if (body instanceof Mob mob && mob.isNoAi()) return 1.0;
            return factor;
        }
        if (entity instanceof ItemEntity) return itemOn ? factor : 1.0;
        if (entity instanceof FallingBlockEntity) return fallingOn ? factor : 1.0;
        if (entity instanceof ExperienceOrb) return orbOn ? factor : 1.0;
        if (entity instanceof AbstractMinecart cart) return minecartOn && onRails(cart) ? factor : 1.0;
        return 1.0;
    }

    private static boolean onRails(AbstractMinecart cart) {
        BlockPos at = cart.blockPosition();
        if (!cart.level().isLoaded(at)) return false;
        return BaseRailBlock.isRail(cart.level().getBlockState(at)) || BaseRailBlock.isRail(cart.level().getBlockState(at.below()));
    }
}
