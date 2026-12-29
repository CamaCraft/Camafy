package net.camacraft.camafy.client.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.AboardPlace;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client half of {@link AboardPlace}: a position the server sends a player that got out of a vehicle on a moving ship
 * is worked out anew from where this client sees that ship, and the player goes on with the ship from that moment. For a
 * seat or a boat that breaks under its rider the server sends no position: this client puts the player down itself.
 *
 * @since 0.1.170
 */
public final class AboardPlaceClient {
    private static final Logger LOG = LoggerFactory.getLogger("Camafy");

    private record Placed(ShipRef ship, Vec3 before) {}

    // game thread only
    @Nullable
    private static AboardPlace.Place told;
    @Nullable
    private static Placed placed;
    /**
     * Where the player was told to be while it still sat here, and its tick then: over a real connection the word that it got
     * up can come a moment after the place, and until then the seat takes the player along.
     */
    @Nullable
    private static AboardPlace.Place sitting;
    private static int satAt;
    private static final int STILL_SITTING = 10;
    /** The ship whose seat broke under the player, and the player's tick then. */
    @Nullable
    private static ShipRef broke;
    private static int brokeAt;
    /** For tests: how many positions were worked out here, and how far off the last one was as it was sent (blocks). */
    public static volatile int count;
    public static volatile double lastOff;

    private AboardPlaceClient() {}

    public static void bootstrap() {
        if (!ModPresence.isLoaded("valkyrienskies")) return;
        AboardPlace.setClientSink(place -> told = place);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, AboardPlaceClient::onMount);
    }

    private static void onMount(EntityMountEvent event) {
        Entity vehicle = event.getEntityBeingMounted();
        if (!(event.getEntityMounting() instanceof LocalPlayer player) || !Patches.isOn(AboardPlace.PATCH)) return;
        AboardPlace.Place t = sitting;
        sitting = null;
        if (event.isMounting() || vehicle == null) return;
        if (t != null && player.tickCount - satAt <= STILL_SITTING) {
            boolean put = putOn(player, ShipRef.of(player.level(), t.ship()), t.place());
            if (AboardPlace.TRACE) LOG.info("[aboard] client tick {}: up from {} only now, put down at {}: {}", player.tickCount, vehicle, t.place(), put);
            return;
        }
        if (!vehicle.isRemoved()) return;
        ShipRef ship = AboardPlace.shipUnder(player, vehicle);
        Vec3 spot = ship == null ? null : AboardPlace.putDownAt(ship, player, vehicle);
        if (AboardPlace.TRACE) LOG.info("[aboard] client tick {}: {} broke, put down at {}", player.tickCount, vehicle, spot);
        if (spot == null || !putOn(player, ship, spot)) return;
        broke = ship;
        brokeAt = player.tickCount;
    }

    private static boolean putOn(LocalPlayer player, ShipRef ship, Vec3 spot) {
        Vec3 at = ship.toWorld(spot), before = at == null ? null : ship.toWorld(spot, ShipRef.Pose.PREV_TICK);
        if (before == null) return false;
        player.setPos(at.x, at.y, at.z);
        aboard(player, new Placed(ship, before));
        return true;
    }

    /** {@code packet} with the place this client sees the player's spot on the ship at, or as it is. */
    public static ClientboundPlayerPositionPacket place(ClientboundPlayerPositionPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) return packet; // (the network thread only hands the packet over)
        AboardPlace.Place t = told;
        told = null;
        if (AboardPlace.TRACE && mc.player != null) LOG.info("[aboard] client tick {}: teleport {} to {}, {} {}, told {}, broke {}", mc.player.tickCount, packet.getId(),
                packet.getX(), packet.getY(), packet.getZ(), t, broke);
        if (t == null || t.teleport() != packet.getId()) {
            // away from the ship after all: the vehicle went, or the player got up from it, because they were sent elsewhere
            if (mc.player != null) {
                if (broke != null && mc.player.tickCount - brokeAt <= 3) ShipEntities.letGo(mc.player, broke.id(), false);
                if (sitting != null && mc.player.tickCount - satAt <= STILL_SITTING) ShipEntities.letGo(mc.player, sitting.ship(), false);
            }
            broke = null;
            sitting = null;
            return packet;
        }
        if (mc.level == null || mc.player == null) return packet;
        ShipRef ship = ShipRef.of(mc.level, t.ship());
        Vec3 at = ship.toWorld(t.place()), before = ship.toWorld(t.place(), ShipRef.Pose.PREV_TICK);
        if (at == null || before == null) return packet;
        placed = new Placed(ship, before);
        sitting = mc.player.isPassenger() ? t : null;
        satAt = mc.player.tickCount;
        lastOff = at.distanceTo(new Vec3(packet.getX(), packet.getY(), packet.getZ()));
        count++;
        return new ClientboundPlayerPositionPacket(at.x, at.y, at.z, packet.getYRot(), packet.getXRot(),
                packet.getRelativeArguments(), packet.getId());
    }

    /** The player is where the packet put it: from here on the ship carries it, drawn on the deck until the next tick too. */
    public static void done() {
        Placed p = placed;
        if (p == null) return;
        placed = null;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) aboard(player, p);
    }

    private static void aboard(LocalPlayer player, Placed p) {
        player.xo = player.xOld = p.before.x;
        player.yo = player.yOld = p.before.y;
        player.zo = player.zOld = p.before.z;
        ShipEntities.stepOff(player, p.ship);
    }
}
