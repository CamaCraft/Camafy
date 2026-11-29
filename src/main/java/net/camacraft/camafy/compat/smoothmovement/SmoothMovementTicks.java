package net.camacraft.camafy.compat.smoothmovement;

import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.tick.ServerTickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.Locale;

/**
 * Smooth Movement judges the server's lag against the tick rate the {@code /tick} command set (0.1.134, patch
 * {@code smooth_movement_tick_rate}).
 *
 * <p>Smooth Movement 3.x (someaddon; All Rights Reserved, nothing of it is copied or compiled against) makes a lagging
 * server move its mobs, items, minecarts, projectiles, falling blocks and experience orbs further each tick, so that
 * they cover the ground they would have covered in the same real time at 20 ticks a second. It takes "lagging" as the
 * last tick's work lasting over 50 ms ({@code ServerTime.onTick}: {@code slownessFactor} = that time over 50, up to 10,
 * and {@code extraTicks} for projectiles and the day), a number that is only right at 20 ticks a second. Camafy's
 * backport of 1.20.3's {@code /tick} changes what a tick is worth:
 * <ul>
 *   <li>at {@code /tick rate 5} a tick has 200 ms; a tick that takes 100 ms is on time, yet Smooth Movement doubled
 *       every mob's stride, so a world slowed on purpose kept mobs at twice the pace of everything else;</li>
 *   <li>frozen ({@code /tick freeze}) and stepped ({@code /tick step}) worlds must move exactly one tick's worth a
 *       tick, whatever the tick costs: a step is how a test or a builder counts;</li>
 *   <li>a sprint ({@code /tick sprint}) runs ticks as fast as it can and must simulate them unchanged.</li>
 * </ul>
 * {@link #afterTick}, called at the end of Smooth Movement's own {@code onTick}: at 20 ticks a second, not frozen and
 * not sprinting, Smooth Movement's numbers stand untouched. Otherwise they are replaced: 1 (no compensation) while
 * frozen, stepping or sprinting, and at another rate the last tick's time over that rate's own milliseconds a tick
 * (between 1 and 10, as Smooth Movement clamps it), with the extra ticks counted from it the way Smooth Movement
 * counts them. Through reflection on its four static fields; a build without them leaves everything as shipped,
 * logged once. Applied only with Smooth Movement 3.x ({@code CamafyMixinPlugin});
 * {@code -Dcamafy.smoothMovementTickRate=false} keeps the mixin out.
 */
public final class SmoothMovementTicks {
    public static final String PATCH = "smooth_movement_tick_rate";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");

    private static volatile boolean bound;
    private static volatile boolean broken;
    private static Field slownessFactor;
    private static Field averageSlownessFactor;
    private static Field extraTicks;
    private static Field extraTickTotal;
    private static Field configHolder;
    private static java.lang.reflect.Method commonConfig;
    private static Field livingSwitch, itemSwitch, minecartSwitch, orbSwitch, fallingSwitch, projectileSwitch;

    private static double carry;
    private static double average = 1.0;
    private static volatile long replaced;
    private static volatile double lastFactor = 1.0;
    private static volatile String lastWhy = "never";

    private SmoothMovementTicks() {
    }

    /**
     * After Smooth Movement worked its lag numbers out for this tick (server thread): replaces them where the tick
     * rate, a freeze or a sprint makes "over 50 ms" the wrong question.
     */
    public static void afterTick(MinecraftServer server, long[] tickTimes, int tickCount) {
        if (broken || !Patches.isOn(PATCH) || !(server instanceof TickRates.Holder)) {
            SmoothMovementStretch.clear();
            return;
        }
        ServerTickRateManager manager = TickRates.of(server);
        boolean held = manager.isFrozen() || manager.isSprinting();
        if (!held && Math.abs(manager.tickrate() - 20.0F) < 0.001F) {
            carry = 0.0;
            average = 1.0;
            // the game's own pace: Smooth Movement's numbers are right, and are what bodies move by this tick
            try {
                bind();
                publish(slownessFactor.getDouble(null), extraTicks.getInt(null));
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
            }
            return;
        }
        double factor = 1.0;
        if (!held && tickCount > 200 && tickTimes != null && tickTimes.length > 0) {
            double millis = tickTimes[Math.floorMod(tickCount, tickTimes.length)] * 1.0E-6;
            double budget = manager.millisecondsPerTick();
            if (budget > 0.0 && millis > budget) factor = Mth.clamp(millis / budget, 1.0, 10.0);
        }
        int extra = 0;
        if (factor > 1.0) {
            carry += factor - 1.0;
            extra = (int) carry;
            carry -= extra;
        } else {
            carry = 0.0;
        }
        average = average * 0.8 + factor * 0.2;
        try {
            bind();
            slownessFactor.setDouble(null, factor);
            averageSlownessFactor.setDouble(null, average);
            extraTicks.setInt(null, extra);
            extraTickTotal.setDouble(null, 0.0);
            publish(factor, extra);
            replaced++;
            lastFactor = factor;
            lastWhy = manager.isFrozen() ? "frozen" : manager.isSprinting() ? "sprinting" : String.format(Locale.ROOT, "rate %.1f", manager.tickrate());
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
        }
    }

    /**
     * This tick's factor and extra ticks to {@link SmoothMovementStretch} (what {@code TickStretch} answers from):
     * the mod's switches are read only when something is stretched, once a tick.
     */
    private static void publish(double factor, int extra) throws ReflectiveOperationException {
        if (!(factor > 1.0) && extra <= 0) {
            SmoothMovementStretch.clear();
            return;
        }
        Object config = commonConfig.invoke(configHolder.get(null));
        SmoothMovementStretch.publish(factor, extra, livingSwitch.getBoolean(config), itemSwitch.getBoolean(config),
                minecartSwitch.getBoolean(config), orbSwitch.getBoolean(config), fallingSwitch.getBoolean(config),
                projectileSwitch.getBoolean(config));
    }

    private static void fail(Exception e) {
        broken = true;
        SmoothMovementStretch.clear();
        LOGGER.warn("[Camafy] Smooth Movement's lag numbers can't be reached in this build; it keeps judging lag against 50 ms a tick whatever /tick says, and bodies count as moved one tick's worth a tick", e);
    }

    private static void bind() throws ReflectiveOperationException {
        if (bound) return;
        Class<?> serverTime = Class.forName("com.smoothmovement.time.ServerTime");
        slownessFactor = serverTime.getField("slownessFactor");
        averageSlownessFactor = serverTime.getField("averageSlownessFactor");
        extraTicks = serverTime.getField("extraTicks");
        Field total = serverTime.getDeclaredField("extraTickTotal");
        total.setAccessible(true);
        extraTickTotal = total;
        Class<?> configuration = Class.forName("com.smoothmovement.config.CommonConfiguration");
        configHolder = configuration.getField("config");
        commonConfig = configHolder.getType().getMethod("getCommonConfig");
        livingSwitch = configuration.getField("enableLivingEntityLagAdjustedMovement");
        itemSwitch = configuration.getField("enableItemLagAdjustedMovement");
        minecartSwitch = configuration.getField("enableMinecartLagAdjustedMovement");
        orbSwitch = configuration.getField("enableExpOrbLagAdjustedMovement");
        fallingSwitch = configuration.getField("enableFallingBlockLagAdjustedMovement");
        projectileSwitch = configuration.getField("enableProjectileLagAdjustedMovement");
        bound = true;
    }

    /** For {@code /camafy patches} and tests: how many ticks' numbers were replaced, the last factor and why. */
    public static String report() {
        return broken ? "can't reach Smooth Movement's numbers" : String.format(Locale.ROOT, "replaced %d ticks; last %.2f (%s)", replaced, lastFactor, lastWhy);
    }
}
