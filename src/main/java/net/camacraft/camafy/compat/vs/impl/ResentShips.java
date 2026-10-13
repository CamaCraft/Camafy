package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.util.log.LogOnce;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.core.impl.game.ships.ShipDataCommon;
import org.valkyrienskies.core.impl.game.ships.ShipObjectClientWorld;
import org.valkyrienskies.core.impl.networking.impl.PacketShipDataCreate;

import java.lang.reflect.Field;

/**
 * Client side: a ship the server sends again while the client still has it replaces the old copy
 * ({@code valkyrienSkies.resentShipsReplaceLoadedOnes}).
 *
 * <p>Valkyrien Skies 2.4.11's client keeps one ship world for every dimension the player visits, and its handler for
 * the server's "create these ships" packet throws when one of them is already there ("Received ship create packet for
 * already loaded ship?!", out of the client ship world's coroutine, so it is only logged) after it has updated the old
 * copy's motion and before it adds the rest of the packet. The old copy keeps its old dimension. That is what froze the
 * owner's client on 2026-10-11 when VS Genesis carried a ship with the player seated on it from the overworld to
 * space: the seat's ship was nowhere in the new dimension on the client, so the player stayed at the seat's shipyard
 * position, whose chunk never draws, and Genesis' transition screen (a {@code ReceivingLevelScreen} that waits for the
 * chunk under the player) kept showing the frame it captured. Here, right before VS's handler runs, each ship of the
 * packet the client already has is removed the way the server's "remove" packet removes it, so VS adds the copy just
 * received: the ship in its new dimension, with its blocks there.
 *
 * <p>Render thread (the client ship world's dispatcher). {@code -Dcamafy.shipCreatesReplace=false} turns it off for a
 * run.
 *
 * @since 0.1.37
 */
public final class ResentShips {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipCreatesReplace"));
    private static volatile Field packetField;
    private static volatile Field managerField;
    private static volatile Field worldField;
    private static volatile boolean broken;
    private static volatile int replaced;
    /** {@code -Dcamafy.resentShipsDropChunks=true}: 0.1.37's replacement, dropping the chunks (a test run's A/B). */
    private static final boolean DROP_CHUNKS = Boolean.getBoolean("camafy.resentShipsDropChunks");
    private static final long NONE = Long.MIN_VALUE;
    /** The ship whose replacement is under way in the client's dimension (render thread). */
    private static long keepChunksOf = NONE;
    private static volatile int keptChunks;
    private static volatile Object unit;
    private static volatile long loggedAt;

    private ResentShips() {}

    /**
     * From the head of VS's create handler (the coroutine {@code handler}, holding the packet and the client network
     * manager): takes out the ships of its packet the client has already.
     */
    public static void beforeCreate(Object handler) {
        if (broken || FORCED_OFF || !CamafyConfig.resentShipsReplaceLoadedOnes()) return;
        try {
            PacketShipDataCreate packet = packet(handler);
            ShipObjectClientWorld world = packet == null ? null : world(handler);
            if (world == null) return;
            for (ShipDataCommon data : packet.getToCreate()) {
                long id = data.getId();
                Ship old = world.getAllShips().getById(id);
                if (old == null) continue;
                String was = old.getChunkClaimDimension(), now = data.getChunkClaimDimension();
                // 0.1.38: in the dimension the client is in, the chunks it holds for the ship are the new copy's too.
                // VS's unload listener drops every chunk of the ship's claim, and the server, which has sent them
                // already, doesn't send them again: the ship stood there with no blocks, invisible, its hull still
                // solid on the server (the player rubber-banding against it).
                boolean keep = !DROP_CHUNKS && now != null && now.equals(ClientShipDimension.current());
                keepChunksOf = keep ? id : NONE;
                try {
                    world.removeShip(id);
                } finally {
                    keepChunksOf = NONE;
                }
                if (keep) keptChunks++;
                replaced++;
                long t = System.nanoTime();
                if (loggedAt == 0L || t - loggedAt > 10_000_000_000L) {
                    loggedAt = t;
                    Camafy.LOGGER.info("[Camafy] Valkyrien Skies' server sent ship {} again while this client still had it ({} -> {}): "
                            + "the new copy replaces the old one (valkyrienSkies.resentShipsReplaceLoadedOnes)", id, was, now);
                }
            }
        } catch (Throwable t) {
            broken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:resent-ships",
                    "Camafy can't replace ships Valkyrien Skies sends again; its own handling stays: {}", t.toString());
        }
    }

    /** VS's unload listener for {@code shipId} keeps the ship's chunks: a replacement in the client's own dimension. */
    public static boolean keepsChunksOf(long shipId) {
        return keepChunksOf == shipId && shipId != NONE;
    }

    /** {@code kotlin.Unit.INSTANCE}, what VS's listener returns (Kotlin is VS's, not on Camafy's classpath). */
    public static Object unit() {
        Object u = unit;
        if (u == null) {
            try {
                unit = u = Class.forName("kotlin.Unit").getField("INSTANCE").get(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return u;
    }

    /** Replacements whose chunks were kept (for the harness). */
    public static int keptChunks() {
        return keptChunks;
    }

    /** Ships replaced so far (for the harness). */
    public static int replaced() {
        return replaced;
    }

    /** The packet VS's handler was launched for: its field of that type. */
    private static PacketShipDataCreate packet(Object handler) throws IllegalAccessException {
        Field p = packetField;
        if (p == null) {
            for (Field f : handler.getClass().getDeclaredFields()) {
                if (f.getType() == PacketShipDataCreate.class) {
                    f.setAccessible(true);
                    packetField = p = f;
                    break;
                }
            }
            if (p == null) throw new IllegalStateException("no packet in " + handler.getClass().getName());
        }
        return (PacketShipDataCreate) p.get(handler);
    }

    /** The client ship world behind VS's handler: its network manager's field of that type. */
    private static ShipObjectClientWorld world(Object handler) throws IllegalAccessException {
        Field m = managerField;
        if (m == null) {
            for (Field f : handler.getClass().getDeclaredFields()) {
                if (f.getType().getName().equals("org.valkyrienskies.core.impl.shadow.EO")) {
                    f.setAccessible(true);
                    managerField = m = f;
                    break;
                }
            }
            if (m == null) throw new IllegalStateException("no network manager in " + handler.getClass().getName());
        }
        Object manager = m.get(handler);
        if (manager == null) return null;
        Field w = worldField;
        if (w == null) {
            for (Field f : manager.getClass().getDeclaredFields()) {
                if (ShipObjectClientWorld.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    worldField = w = f;
                    break;
                }
            }
            if (w == null) throw new IllegalStateException("no client ship world in " + manager.getClass().getName());
        }
        return (ShipObjectClientWorld) w.get(manager);
    }
}
