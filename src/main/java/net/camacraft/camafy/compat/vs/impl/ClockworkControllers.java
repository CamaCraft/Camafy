package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.valkyrienskies.core.api.ships.LoadedServerShip;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * VS Clockwork's balloon and wander controllers come off a ship Valkyrien Skies has scaled below 1 while they hold nothing
 * ({@code valkyrienSkies.clockworkControllersOffSmallShips} in camafy-common.toml; {@code
 * -Dcamafy.clockworkControllersOffSmallShips=false} for a run).
 *
 * <p><b>Why.</b> Clockwork 0.5.8 attaches its {@code BalloonController} and {@code WanderShipControl} to ships as they are made
 * and, holding no balloon or wander block, still turns the ship toward upright every physics step with a torque of up to
 * 10 N m (the gravity's 10 times the tilt, in world axes). On a full-size ship that is nothing; on a ship VS Genesis has
 * scaled to 1/16 for its space, whose inertia is the sixteenth power of 16 smaller, it is about 250 rad/s a step: the ship
 * leaves a planet turned on its side (Genesis puts the planet under it), the torque throws it round, and it tumbles between
 * 0 and 340 rad/s for as long as it stays tilted, held by a physgun or not (the owner's ships 494, 522 and 550 of
 * 2026-11-06 and 07). Camafy 0.1.79's trace showed the torque applied by something outside Camafy with no force; the ship
 * stayed at rest with Clockwork left out, and spun with VMod or Trackwork left out.
 *
 * <p><b>How.</b> Every server tick, each loaded ship below scale 1 that carries one of the two controllers with nothing in
 * it has it taken off ({@code setAttachment(class, null)}); one log line per ship. A controller with balloons or wander
 * blocks in it is left alone, as is any ship at scale 1 and up. Everything is reached by reflection: without Clockwork, or
 * with a build whose controllers can't be read, nothing is done. Since 0.1.80.
 */
public final class ClockworkControllers {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.clockworkControllersOffSmallShips"));
    private static final String[] CLASSES = {
            "org.valkyrienskies.clockwork.content.forces.BalloonController",
            "org.valkyrienskies.clockwork.content.forces.WanderShipControl"};
    /** The map each controller keeps its blocks in: empty, the controller does nothing useful. */
    private static final String[] CONTENTS = {"getBalloons", "getWanderBlocks"};
    private static final Set<Long> LOGGED = ConcurrentHashMap.newKeySet();
    private static volatile Class<?>[] classes;
    private static volatile Method[] contents;
    private static volatile boolean broken;

    private ClockworkControllers() {
    }

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (FORCED_OFF || broken || event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
                || !CamafyConfig.clockworkControllersOffSmallShips() || !setUp()) return;
        try {
            VsTyped.forEachLoaded(level, loaded -> {
                if (!(loaded instanceof LoadedServerShip ship)) return;
                double scale = VsTyped.scale(ship);
                if (!(scale < 1.0 - 1.0e-6)) return;
                strip(ship, scale);
            });
        } catch (Throwable t) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] Clockwork's controllers can't be taken off scaled ships; left as they are for this session: {}", t.toString());
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        LOGGED.clear();
    }

    private static boolean setUp() {
        Class<?>[] c = classes;
        if (c != null) return c.length > 0;
        Class<?>[] found = new Class<?>[CLASSES.length];
        Method[] getters = new Method[CLASSES.length];
        if (ModPresence.isLoaded("vs_clockwork")) {
            for (int i = 0; i < CLASSES.length; i++) {
                try {
                    found[i] = Class.forName(CLASSES[i]);
                    try {
                        getters[i] = found[i].getMethod(CONTENTS[i]);
                    } catch (NoSuchMethodException e) {
                        getters[i] = null; // a build without the getter: taken off regardless of content
                    }
                } catch (Throwable t) {
                    found[i] = null;
                }
            }
        }
        boolean any = false;
        for (Class<?> k : found) any |= k != null;
        contents = getters;
        classes = any ? found : new Class<?>[0];
        return any;
    }

    private static void strip(LoadedServerShip ship, double scale) {
        Class<?>[] c = classes;
        Method[] getters = contents;
        for (int i = 0; i < c.length; i++) {
            Class<?> k = c[i];
            if (k == null) continue;
            Object controller;
            try {
                controller = ship.getAttachment(k);
            } catch (Throwable t) {
                continue;
            }
            if (controller == null) continue;
            if (getters[i] != null) {
                try {
                    Object held = getters[i].invoke(controller);
                    if (held instanceof Map<?, ?> m && !m.isEmpty()) continue;
                } catch (Throwable t) {
                    continue; // can't tell what it holds: left alone
                }
            }
            remove(ship, k);
            if (LOGGED.add(ship.getId() * 31 + i)) {
                Camafy.LOGGER.info(String.format(Locale.ROOT, "[Camafy] ship %d at scale %.4f: Clockwork's %s taken off, it held nothing "
                        + "(valkyrienSkies.clockworkControllersOffSmallShips)", ship.getId(), scale, k.getSimpleName()));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void remove(LoadedServerShip ship, Class<T> k) {
        ship.setAttachment(k, null);
    }
}
