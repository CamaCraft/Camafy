package net.camacraft.camafy.client.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipPathNet;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.LogicalSide;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The client half of a {@code restart} path's jump ({@code ShipPathJump}): told that a ship is about to jump back to its
 * first node, the client lets go of it for every body it moves or draws standing on it, and keeps letting go of it until
 * it has seen the jump, so neither its own drag of the local player nor the ship-relative position Valkyrien Skies sends
 * the server for it carries anyone along; then it answers, and the server makes the jump.
 *
 * <p>Two points of a tick: at the end of the local player's own tick (after its move, in which VS counts it as standing
 * on the deck again, and before it sends its position, with VS's ship-relative one), and at the end of the client's tick
 * (before VS's drag pass, which runs after it) for every body standing on the ship where it was.
 *
 * @since 0.1.138
 */
public final class ShipPathRidersClient {
    /** A ship this client lets go of: where it was and where it goes, its reach, and how long since it was told. */
    private static final class Hold {
        final long shipId;
        final Vec3 from, to;
        final double radius;
        int age;
        int seenAt = -1;

        Hold(ShipPathNet.Release msg) {
            shipId = msg.shipId();
            from = msg.from();
            to = msg.to();
            radius = msg.radius();
        }
    }

    /** Ticks a hold lasts after the client has seen the jump, and at most. */
    private static final int AFTER_SEEN = 10, MAX_AGE = 200;
    private static final List<Hold> HOLDS = new ArrayList<>();
    /** For the harness: holds received, and bodies let go of by them. */
    public static volatile int received, letGo;

    private ShipPathRidersClient() {}

    public static void bootstrap(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("valkyrienskies")) return;
        ShipPathNet.setClientSink(ShipPathRidersClient::receive);
        forgeBus.addListener(ShipPathRidersClient::onPlayerTick);
        forgeBus.addListener(ShipPathRidersClient::onClientTick);
    }

    private static void receive(ShipPathNet.Release msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        HOLDS.removeIf(h -> h.shipId == msg.shipId());
        HOLDS.add(new Hold(msg));
        received++;
        letGoOfOwn(mc);
        ShipPathNet.answer(msg.shipId());
    }

    /** The local player and the vehicle it steers let go of every ship held. */
    private static void letGoOfOwn(Minecraft mc) {
        Entity player = mc.player;
        if (player == null || HOLDS.isEmpty()) return;
        Entity root = player.getRootVehicle();
        for (Hold h : HOLDS) {
            if (ShipEntities.letGo(player, h.shipId, false)) letGo++;
            if (root != player && root.isControlledByLocalInstance() && ShipEntities.letGo(root, h.shipId, false)) letGo++;
        }
    }

    private static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (HOLDS.isEmpty() || event.phase != TickEvent.Phase.END || event.side != LogicalSide.CLIENT) return;
        Minecraft mc = Minecraft.getInstance();
        if (event.player != mc.player) return;
        letGoOfOwn(mc);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (HOLDS.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            HOLDS.clear();
            return;
        }
        for (Iterator<Hold> it = HOLDS.iterator(); it.hasNext(); ) {
            Hold h = it.next();
            h.age++;
            ShipRef ship = Ships.byId(level, h.shipId);
            Vec3 at = ship == null ? null : ship.position();
            if (h.seenAt < 0 && at != null && (at.distanceTo(h.to) < 2.0 || at.distanceTo(h.from) > 4.0)) h.seenAt = h.age;
            if (h.age > MAX_AGE || h.seenAt >= 0 && h.age - h.seenAt > AFTER_SEEN) {
                it.remove();
                continue;
            }
            // every body drawn standing on the ship where it was (the local player's own moves are let go of above)
            AABB box = new AABB(h.from, h.from).inflate(h.radius + 3.0);
            for (Entity e : level.getEntities((Entity) null, box, e -> !e.isPassenger())) {
                if (ShipEntities.letGo(e, h.shipId, false)) letGo++;
            }
        }
    }
}
