package net.camacraft.camafy.client.compat.smoothmovement;

import net.camacraft.camafy.compat.smoothmovement.SmoothMovementTicks;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;

/**
 * After a {@code /tick sprint}, Smooth Movement's client takes the server for normal again at once (0.1.134, part of
 * the patch {@code smooth_movement_tick_rate}).
 *
 * <p>Smooth Movement 3.x's client works the server's slowness out from how many client ticks pass between the packets
 * the server sends every 20 of its ticks. Packets that come sooner are counted ({@code tooFastPackets} on its
 * {@code ClientLevel} mixin); from ten on it takes the server for one that sends them every tick, measures the
 * interval against 1 tick instead of 20, and only counts one back for every packet that comes on time. A sprint sends
 * those packets every few client ticks: 1,500 sprinted ticks left the count at 75, and for over a minute after the
 * sprint the client read the normal 20-tick interval as a server ten times too slow, drawing every mob and player with
 * a 30-tick glide (a second and a half behind where it was).
 *
 * <p>The count is held at ten here, once a client tick: the first packet that comes on time after a sprint takes it
 * below ten and the interval is measured against 20 ticks again. A server that really sends the packets every tick
 * keeps the count at ten, as before. By reflection on the one field (found by name on the level's class once);
 * without it nothing is done, logged once. Registered only with Smooth Movement loaded and the patch on.
 */
public final class SmoothMovementSprints {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final int HELD_AT = 10;

    private static Class<?> boundTo;
    private static Field tooFastPackets;
    private static boolean broken;
    private static long held;

    private SmoothMovementSprints() {
    }

    public static void init(IEventBus forge) {
        if (!ModList.get().isLoaded("smoothmovement") || !Patches.isOn(SmoothMovementTicks.PATCH)) return;
        forge.addListener(SmoothMovementSprints::onClientTick);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || broken) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        try {
            Field field = field(level.getClass());
            if (field == null) return;
            if (field.getInt(level) > HELD_AT) {
                field.setInt(level, HELD_AT);
                held++;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            LOGGER.warn("[Camafy] Smooth Movement's count of early time packets can't be reached in this build; after a /tick sprint its client takes the server for slow for a while", e);
        }
    }

    private static Field field(Class<?> levelClass) {
        if (boundTo == levelClass) return tooFastPackets;
        boundTo = levelClass;
        tooFastPackets = null;
        for (Class<?> c = levelClass; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == int.class && f.getName().contains("tooFastPackets")) {
                    f.setAccessible(true);
                    tooFastPackets = f;
                    return f;
                }
            }
        }
        LOGGER.info("[Camafy] Smooth Movement's client level has no count of early time packets in this build: nothing to hold after a /tick sprint");
        return null;
    }

    /** For tests: how many client ticks the count was brought back to ten. */
    public static long held() {
        return held;
    }
}
