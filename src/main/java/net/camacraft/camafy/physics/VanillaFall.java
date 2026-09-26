package net.camacraft.camafy.physics;

import net.camacraft.camafy.util.math.Units;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Fall distance and impact speed, related the way vanilla actually moves a falling living
 * entity: each tick {@code v' = (v + 0.08) * 0.98} blocks per tick, with the distance
 * accruing one move per tick.
 *
 * <p>Use this rather than {@code sqrt(2 * 9.81 * h)}. Vanilla gravity is 0.08 blocks per tick
 * squared, which is 32 m/s squared, not 9.81, and the drag matters at speed: a 20-block fall
 * lands at about 29.9 m/s here, where the free-fall formula gives 19.8, a third low. Being a
 * table walk, it also agrees with the fall damage vanilla deals for the same drop, so a
 * 20-block fall bills exactly vanilla's {@code 20 - 3 = 17}.
 */
public final class VanillaFall {
    /** Vanilla's gravity on living entities, blocks per tick squared. */
    public static final double GRAVITY_BPT = 0.08;
    /** Vanilla's per-tick vertical drag on living entities. */
    public static final double DRAG = 0.98;
    /** Falls up to this many blocks do no damage (vanilla's hard-coded 3 in 1.20.1). */
    public static final float SAFE_FALL_DISTANCE = 3.0F;
    /** Vanilla terminal falling speed, 3.92 blocks per tick. */
    public static final double TERMINAL_SPEED_MPS = Units.bptToMps(GRAVITY_BPT * DRAG / (1.0 - DRAG));

    /**
     * 400 ticks of free fall is about 1500 blocks and within rounding of terminal velocity, so
     * any real impact speed lands inside the table.
     */
    private static final int TABLE_TICKS = 400;

    private static final double[] SPEED_MPS = new double[TABLE_TICKS];
    private static final double[] DISTANCE = new double[TABLE_TICKS];

    static {
        double v = 0.0, d = 0.0;
        for (int i = 0; i < TABLE_TICKS; i++) {
            v = (v + GRAVITY_BPT) * DRAG;
            d += v;
            SPEED_MPS[i] = Units.bptToMps(v);
            DISTANCE[i] = d;
        }
    }

    private VanillaFall() {}

    /**
     * The fall distance (blocks) a vanilla living entity dropping from rest needs to hit the
     * ground at {@code impactSpeedMps}. Monotonic; speeds at or above terminal clamp to the
     * table's end (past terminal, distance cannot be recovered from speed anyway).
     */
    public static double equivalentFallDistance(double impactSpeedMps) {
        if (impactSpeedMps <= 0) return 0;
        if (impactSpeedMps >= SPEED_MPS[TABLE_TICKS - 1]) return DISTANCE[TABLE_TICKS - 1];

        int lo = 0;
        int hi = TABLE_TICKS - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (SPEED_MPS[mid] < impactSpeedMps) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }

        if (lo == 0) {
            return DISTANCE[0] * (impactSpeedMps / SPEED_MPS[0]);
        }
        double denom = SPEED_MPS[lo] - SPEED_MPS[lo - 1];
        double t = denom > 0 ? (impactSpeedMps - SPEED_MPS[lo - 1]) / denom : 0.0;
        return DISTANCE[lo - 1] + t * (DISTANCE[lo] - DISTANCE[lo - 1]);
    }

    /**
     * The inverse: the speed (m/s) a vanilla living entity dropping from rest has after
     * falling {@code blocks}: 3 blocks is about 12.3 m/s, 20 blocks about 29.9 m/s. Monotonic;
     * heights past the table clamp to terminal velocity.
     */
    public static double impactSpeedForFallDistance(double blocks) {
        if (blocks <= 0) return 0;
        if (blocks >= DISTANCE[TABLE_TICKS - 1]) return SPEED_MPS[TABLE_TICKS - 1];

        int lo = 0;
        int hi = TABLE_TICKS - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (DISTANCE[mid] < blocks) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }

        if (lo == 0) {
            return SPEED_MPS[0] * (blocks / DISTANCE[0]);
        }
        double denom = DISTANCE[lo] - DISTANCE[lo - 1];
        double t = denom > 0 ? (blocks - DISTANCE[lo - 1]) / denom : 0.0;
        return SPEED_MPS[lo - 1] + t * (SPEED_MPS[lo] - SPEED_MPS[lo - 1]);
    }

    /** The extra safe distance Jump Boost gives: its level (amplifier + 1), or 0 without it. */
    public static float jumpBoostBonus(LivingEntity entity) {
        MobEffectInstance jump = entity.getEffect(MobEffects.JUMP);
        return jump == null ? 0.0F : (float) (jump.getAmplifier() + 1);
    }

    /**
     * Exactly vanilla's {@code LivingEntity.calculateFallDamage} (protected there): the damage,
     * before armour and Feather Falling, of a fall of {@code fallDistance} blocks scaled by
     * {@code multiplier}. Zero or negative means no damage; fall-immune entity types give 0.
     */
    public static int fallDamage(LivingEntity entity, float fallDistance, float multiplier) {
        if (entity.getType().is(EntityTypeTags.FALL_DAMAGE_IMMUNE)) return 0;
        return Mth.ceil((fallDistance - SAFE_FALL_DISTANCE - jumpBoostBonus(entity)) * multiplier);
    }
}
