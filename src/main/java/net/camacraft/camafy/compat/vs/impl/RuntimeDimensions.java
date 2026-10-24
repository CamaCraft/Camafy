package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dimensions made or deleted while the server runs, for Valkyrien Skies 2.4.11 ({@code valkyrienSkies.runtimeDimensions}).
 *
 * <p><b>Cause:</b> VS's server ship world checks the order of what happens to it every tick: players set, the tick
 * started ({@code preTickGame}, from VS's inject at the head of {@code tickServer}), dimensions, blocks and chunks
 * updated, the tick finished ({@code postTickGame}, at its tail), changes taken, reset. A dimension may only be added,
 * changed or removed inside that window. VS adds one from {@code ServerLevel}'s constructor, so a level built while the
 * server runs (Multiworld's {@code /mw create}, anything on Nucleoid's Fantasy) is added when that runs: a command is a
 * packet, and packets are handled between ticks, after the reset. The next tick's {@code setPlayers} then found the
 * dimension change out of place and threw "Constraints failed", which stops the server. VS's own removal of a level
 * that went away is no better: its pre-tick removes it after setting the players and before starting the tick. And
 * Fantasy ticks a world it has just made, outside the server's tick, so VS's level post-tick hands over that level's
 * chunk updates out of turn as well.
 *
 * <p><b>Fix:</b> {@code mixin.vs.ServerShipWorldDimensionsMixin} hands such a call (a dimension added, changed or removed,
 * or chunk updates) here when it comes outside a tick
 * (after the server's first tick has begun; the dimensions VS adds while the server starts are left alone), and it is
 * made at the start of the next tick (Forge's server tick START, which runs after VS's pre-tick and before its
 * post-tick), in the order the calls came. A removal is not made at all: VS keeps the dimension until the server stops
 * ({@link #keepRemoved}). {@code -Dcamafy.runtimeDimensions=false} forces it off for a run.
 */
public final class RuntimeDimensions {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.runtimeDimensions"));
    private static final List<Runnable> WAITING = new ArrayList<>();
    /** Dimensions whose level went away while the server ran, still known to VS (see {@link #keepRemoved}). */
    private static final Set<String> KEPT = new HashSet<>();
    private static volatile boolean ticking;
    private static volatile boolean started;
    private static boolean replaying;

    private RuntimeDimensions() {}

    /** Called from {@code CamafyVs.init} with Valkyrien Skies present. */
    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.HIGHEST, RuntimeDimensions::onTickStart);
        forge.addListener(EventPriority.LOWEST, RuntimeDimensions::onTickEnd);
        forge.addListener((ServerAboutToStartEvent e) -> reset());
        forge.addListener((ServerStoppedEvent e) -> reset());
    }

    /**
     * Whether VS's call {@code what} for {@code dimension} must wait for the next tick; if so it is kept and made then.
     * False (VS goes on now) inside a tick, while the server starts, while replaying, or with the switch off.
     * {@code what} null: a chunk update, not logged.
     */
    public static boolean defer(@org.jetbrains.annotations.Nullable String what, String dimension, Runnable call) {
        if (!wouldDefer()) return false;
        synchronized (WAITING) {
            WAITING.add(call);
        }
        if (what != null) {
            Camafy.LOGGER.info("[Camafy] Valkyrien Skies: {} dimension {} at the start of the next tick (valkyrienSkies.runtimeDimensions)",
                    what, dimension);
        }
        return true;
    }

    /**
     * VS is asked to forget a dimension whose level went away while the server ran (Multiworld's {@code /mw delete}):
     * it keeps it until the server stops instead. VS 2.4.11 can't drop one safely while running: its post-tick went on
     * handling the dimension's ground body and its ships, and stopped the server with a NullPointerException (removed
     * inside a tick) or a "missing in the map" (removed where VS's pre-tick removes it). A kept dimension is an idle
     * entry and a ground body with no terrain. True: VS's call is skipped.
     */
    public static boolean keepRemoved(String dimension) {
        if (FORCED_OFF || !started || !CamafyConfig.runtimeDimensions()) return false;
        synchronized (KEPT) {
            KEPT.add(dimension);
        }
        Camafy.LOGGER.info("[Camafy] Valkyrien Skies keeps dimension {} until the server stops: it can't forget a dimension while"
                + " running (valkyrienSkies.runtimeDimensions)", dimension);
        return true;
    }

    /** A dimension made again after its level went away: VS still has it ({@link #keepRemoved}), so it isn't added twice. */
    public static boolean alreadyKept(String dimension) {
        synchronized (KEPT) {
            if (!KEPT.remove(dimension)) return false;
        }
        Camafy.LOGGER.info("[Camafy] Valkyrien Skies still has dimension {} from before; it is used again", dimension);
        return true;
    }

    /** Whether a call to VS's ship world now would be kept for the next tick. */
    public static boolean wouldDefer() {
        return !FORCED_OFF && !replaying && started && !ticking && CamafyConfig.runtimeDimensions();
    }

    private static void onTickStart(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        started = true;
        ticking = true;
        List<Runnable> calls;
        synchronized (WAITING) {
            if (WAITING.isEmpty()) return;
            calls = new ArrayList<>(WAITING);
            WAITING.clear();
        }
        replaying = true;
        try {
            for (Runnable call : calls) {
                try {
                    call.run();
                } catch (RuntimeException e) {
                    Camafy.LOGGER.error("[Camafy] Valkyrien Skies refused a dimension change it was handed a tick late", e);
                }
            }
        } finally {
            replaying = false;
        }
    }

    private static void onTickEnd(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) ticking = false;
    }

    private static void reset() {
        started = false;
        ticking = false;
        synchronized (KEPT) {
            KEPT.clear();
        }
        synchronized (WAITING) {
            WAITING.clear();
        }
    }
}
