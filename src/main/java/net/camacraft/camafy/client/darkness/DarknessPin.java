package net.camacraft.camafy.client.darkness;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.clientmods.DarknessSync;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * True Darkness's settings held to what the server sent ({@code camafy:darkness}, {@link DarknessSync}; 0.1.74). The
 * mod keeps its nine settings in static fields of {@code grondag.darkness.Darkness}, read from darkness.properties at
 * startup and written by its config screen; this sets them by reflection when the server's settings arrive, sets them
 * again on any client tick that finds them changed (the config screen's Done, a file reload), and puts the player's
 * own values back on disconnect. Nothing happens in single player (the host's own settings are theirs) unless
 * {@code -Dcamafy.darknessPinLocal=true}, which the harness sets. Stands down with a log line when the mod isn't loaded
 * or its fields aren't where 2.0.103 keeps them.
 */
public final class DarknessPin {
    private static final String CLASS = "grondag.darkness.Darkness";
    /** The mod's field for each setting, in the Settings record's order. */
    private static final String[] FIELDS = {"darkOverworld", "darkDefault", "darkNether", "darkNetherFogConfigured", "darkEnd",
            "darkEndFogConfigured", "darkSkyless", "ignoreMoonPhase", "blockLightOnly"};
    private static boolean looked, available;
    private static Map<String, Field> fields;
    private static Method compute;
    private static DarknessSync.Settings pinned;
    private static Map<String, Object> saved;
    private static int reassertions;

    private DarknessPin() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END) return;
            DarknessSync.Settings s = pinned;
            if (s == null) return;
            if (!matches(s)) {
                apply(s);
                reassertions++;
            }
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> unpin());
    }

    /** Whether True Darkness is loaded and its settings can be reached. */
    public static synchronized boolean available() {
        if (looked) return available;
        looked = true;
        if (!ModPresence.isLoaded(DarknessSync.MOD_ID)) return false;
        try {
            Class<?> darkness = Class.forName(CLASS);
            Map<String, Field> found = new LinkedHashMap<>();
            for (String name : FIELDS) {
                Field f = darkness.getDeclaredField(name);
                f.setAccessible(true);
                found.put(name, f);
            }
            Method m = darkness.getDeclaredMethod("computeConfigValues");
            m.setAccessible(true);
            fields = found;
            compute = m;
            available = true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] True Darkness's settings can't be held to the server's ({}): {}", ModPresence.version(DarknessSync.MOD_ID), e.toString());
        }
        return available;
    }

    /** The server's settings arrived (on the client thread). */
    public static synchronized void onSettings(DarknessSync.Settings s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer() && !Boolean.getBoolean("camafy.darknessPinLocal")) return;
        if (!available()) return;
        if (saved == null) saved = read();
        pinned = s;
        apply(s);
        Camafy.LOGGER.info("[Camafy] True Darkness: the server's settings are in force while connected ({})", s);
    }

    /** The player's own settings back; nothing when none were pinned. */
    public static synchronized void unpin() {
        if (pinned == null) return;
        pinned = null;
        if (saved != null) {
            write(saved);
            saved = null;
            Camafy.LOGGER.info("[Camafy] True Darkness: the player's own settings are back");
        }
    }

    /** The settings in force from the server, or null. */
    public static DarknessSync.Settings pinned() {
        return pinned;
    }

    /** How many times the settings were set again after something changed them. */
    public static int reassertions() {
        return reassertions;
    }

    /** The mod's current values by field name (empty when the mod isn't reachable). */
    public static synchronized Map<String, Object> current() {
        return available() ? read() : Map.of();
    }

    private static Object[] values(DarknessSync.Settings s) {
        return new Object[]{s.darkOverworld(), s.darkDefault(), s.darkNether(), s.darkNetherFog(), s.darkEnd(), s.darkEndFog(),
                s.darkSkyless(), s.ignoreMoonPhase(), s.onlyAffectBlockLight()};
    }

    private static synchronized boolean matches(DarknessSync.Settings s) {
        if (!available()) return true;
        Object[] want = values(s);
        try {
            for (int i = 0; i < FIELDS.length; i++) {
                Object have = fields.get(FIELDS[i]).get(null);
                if (have instanceof Double d && want[i] instanceof Double w) {
                    if (Math.abs(d - w) > 1e-9) return false;
                } else if (!want[i].equals(have)) {
                    return false;
                }
            }
            return true;
        } catch (ReflectiveOperationException e) {
            return true;
        }
    }

    private static synchronized void apply(DarknessSync.Settings s) {
        if (!available()) return;
        Object[] want = values(s);
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < FIELDS.length; i++) m.put(FIELDS[i], want[i]);
        write(m);
    }

    private static Map<String, Object> read() {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            for (String name : FIELDS) out.put(name, fields.get(name).get(null));
        } catch (ReflectiveOperationException e) {
            Camafy.LOGGER.warn("[Camafy] True Darkness's settings couldn't be read: {}", e.toString());
        }
        return out;
    }

    private static void write(Map<String, Object> values) {
        try {
            for (Map.Entry<String, Object> e : values.entrySet()) {
                Field f = fields.get(e.getKey());
                if (f != null) f.set(null, e.getValue());
            }
            compute.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] True Darkness's settings couldn't be set: {}", e.toString());
        }
    }
}
