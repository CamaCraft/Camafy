package net.camacraft.camafy.client.compat.smoothmovement;

import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;

/**
 * Smooth Movement's client draws mobs and other players in step while the server ticks faster than 20 a second
 * (0.1.161, patch {@code smooth_movement_fast_ticks}).
 *
 * <p>Smooth Movement 3.x's client (someaddon; All Rights Reserved, nothing of it is copied or compiled against) works
 * out how slow the server is from the client ticks that pass between two packets the server sends every 20 of its own
 * ticks (its score packet with the mod on the server, the time packet without), and makes every mob and player glide
 * over three ticks times that slowness, up to 30. A packet that comes after fewer than 20 client ticks is counted
 * ({@code tooFastPackets} on its {@code ClientLevel} mixin), and from ten on it takes the server for one that sends the
 * packet every tick: the interval is then measured against 1 tick instead of 20.
 *
 * <p>With {@code /tick rate} above 20 the server does tick faster than the client, which never ticks more than 20
 * times a second (1.20.3's rule, Camafy's too): at 40 a second the packet comes every 10 client ticks, the count
 * passes ten within five seconds, and the client reads those 10 ticks as a server ten times too slow. Every mob and
 * every other player is then drawn gliding toward where it was a second and a half ago. Measured in the pack with a
 * player walking a course (harness {@code smooth_move_rates}): at 40 a second it was drawn 28 of its ticks behind, five
 * blocks from where it was, a 1.25-block hop 0.55 high and a jump up a ledge as a slope through the ledge's corner (up
 * to 0.75 blocks above and 1.56 below where it had been at that spot); at 60 a second 22 ticks and 4.2 blocks, at 100 a
 * second 14 ticks and 2.8 blocks, during a {@code /tick sprint} 11 ticks and 2.4 blocks. At 20 a second, and below,
 * it is 4 ticks, one block and a hop of 1.25.
 *
 * <p>Early packets are no sign of a server that sends them every tick where the reason is known: with the mod on the
 * server (its score packet goes out every 20 server ticks by its own code, so an early one can only be a server
 * ticking faster than the client), or with the level's tick rate above 20. In both cases the count is put back to zero
 * here, once a client tick, so the interval stays measured against 20 ticks: at a higher rate and through a sprint the
 * client reads the server as on time (1.0) and draws bodies with the game's own three-tick glide (3 to 4 ticks and 0.8
 * blocks behind at 40, 60 and 100 a second and in a sprint, the hop 1.08 to 1.14 high), and a server that falls behind
 * is still read as slow by as much as it is. Elsewhere (a server without the mod at 20 a second) the count is left
 * alone. By reflection on the two fields (found by name on the level's class once); without them nothing is done,
 * logged once. Registered only with Smooth Movement 3.x loaded and the patch on;
 * {@code -Dcamafy.smoothMovementFastTicks=false} leaves it out.
 */
public final class SmoothMovementFastTicks {
    public static final String PATCH = "smooth_movement_fast_ticks";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");

    private static Class<?> boundTo;
    private static Field tooFastPackets;
    private static Field serverSide;
    private static boolean broken;
    private static long cleared;

    private SmoothMovementFastTicks() {
    }

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH) || "false".equalsIgnoreCase(System.getProperty("camafy.smoothMovementFastTicks"))) return;
        String version = ModList.get().getModContainerById("smoothmovement").map(c -> c.getModInfo().getVersion().toString()).orElse(null);
        if (version == null || !version.startsWith("1.20.1-3.")) return;
        forge.addListener(SmoothMovementFastTicks::onClientTick);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || broken) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        try {
            if (!bind(level.getClass())) return;
            if (tooFastPackets.getInt(level) <= 0) return;
            boolean known = (serverSide != null && serverSide.getBoolean(level)) || TickRates.of(level).tickrate() > 20.001F;
            if (!known) return;
            tooFastPackets.setInt(level, 0);
            cleared++;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            LOGGER.warn("[Camafy] Smooth Movement's count of early packets can't be reached in this build; while the server ticks faster than 20 a second its client draws mobs and players gliding far behind", e);
        }
    }

    private static boolean bind(Class<?> levelClass) {
        if (boundTo == levelClass) return tooFastPackets != null;
        boundTo = levelClass;
        tooFastPackets = null;
        serverSide = null;
        for (Class<?> c = levelClass; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (tooFastPackets == null && f.getType() == int.class && f.getName().contains("tooFastPackets")) {
                    f.setAccessible(true);
                    tooFastPackets = f;
                } else if (serverSide == null && f.getType() == boolean.class && f.getName().contains("serversideSmoothMovement")) {
                    f.setAccessible(true);
                    serverSide = f;
                }
            }
        }
        if (tooFastPackets == null) {
            LOGGER.info("[Camafy] Smooth Movement's client level has no count of early packets in this build: nothing to hold while the server ticks faster than 20 a second");
        }
        return tooFastPackets != null;
    }

    /** For tests: how many client ticks the count was put back to zero. */
    public static long cleared() {
        return cleared;
    }
}
