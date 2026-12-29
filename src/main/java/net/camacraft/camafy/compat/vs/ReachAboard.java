package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * How far a player reaches aboard a moving ship (patch {@code vs_reach_aboard}).
 *
 * <p>Valkyrien Skies measures the reach to a ship's block, or to a body on its deck, from where the server last had the
 * player's eyes in the world. On a moving ship that is up to two and a half ticks of its flight behind: four blocks at
 * 30 m/s, twelve at 100, so the server refused levers, doors, blocks to break and mobs within arm's length. The player's
 * place on the ship has no such lag ({@link ShipEntities#reportedOnShip}). What the first measure refuses is measured
 * once more from there. The same way the server looked for the items at a player's feet blocks behind it, and they
 * stayed on the deck.
 *
 * @since 0.1.170
 */
public final class ReachAboard {
    public static final String PATCH = "vs_reach_aboard";

    /**
     * A reported place further from where the server has the player than this many ticks of the ship's motion, those its
     * connection takes (up to {@value #LATENCY} ms) and a block, isn't believed.
     */
    private static final double TICKS = 5.0;
    private static final int LATENCY = 250;
    /** How many ticks of its ship's flight the server has a player behind it at the most. */
    public static final double MOST_TICKS = TICKS + LATENCY / 50.0;
    /** A deck that moves less than this in a tick (blocks) is at rest: the server has the player where it is. */
    private static final double AT_REST = 1.0e-3;

    private ReachAboard() {}

    /** Whether the middle of the block is within {@code reach} of the player's eyes where it stands on its ship. */
    public static boolean block(ServerPlayer player, BlockPos pos, double reach) {
        Vec3 gap = gap(player);
        if (gap == null) return false;
        Vec3 eyes = player.getEyePosition().add(gap);
        ShipRef ship = Ships.managing(player.level(), pos);
        Vec3 middle = Vec3.atCenterOf(pos), at = ship == null ? middle : ship.toWorld(middle);
        return at != null && eyes.distanceToSqr(at) < reach * reach;
    }

    /** The same for a body's near side, on the line to its middle. */
    public static boolean body(ServerPlayer player, Entity body, double reach) {
        Vec3 gap = gap(player);
        if (gap == null) return false;
        Vec3 eyes = player.getEyePosition().add(gap);
        // (what hangs on a ship's blocks is among them)
        ShipRef ship = Ships.managing(body);
        Vec3 from = ship == null ? eyes : ship.toShip(eyes);
        if (from == null) return false;
        Vec3 middle = body.getBoundingBox().getCenter(), near = body.getBoundingBox().clip(from, middle).orElse(from);
        if (ship != null) near = ship.toWorld(near);
        return near != null && eyes.distanceToSqr(near) < reach * reach;
    }

    /** The box in which a player looks for what it touches, where it stands on its ship. */
    public static AABB touching(Player player, AABB box) {
        Vec3 gap = player instanceof ServerPlayer server ? gap(server) : null;
        return gap == null ? box : box.move(gap);
    }

    @Nullable
    private static Vec3 gap(ServerPlayer player) {
        return Patches.isOn(PATCH) ? behind(player) : null;
    }

    /**
     * From where the server has the player to its place on the ship, on the ship's pose of now; null where no moving ship
     * carries it.
     */
    @Nullable
    public static Vec3 behind(ServerPlayer player) {
        Vec3 place = ShipEntities.reportedOnShip(player);
        return place == null ? null : behind(player, ShipEntities.standingOn(player, 25), place);
    }

    /** The same for a {@code place} of a {@code ship} that is known otherwise. */
    @Nullable
    static Vec3 behind(ServerPlayer player, @Nullable ShipRef ship, Vec3 place) {
        Vec3 now = ship == null ? null : ship.toWorld(place);
        if (now == null) return null;
        double flown = ship.travelPerTick(now), far = (TICKS + Math.min(player.latency, LATENCY) / 50.0) * flown + 1.0;
        Vec3 gap = now.subtract(player.position());
        return flown < AT_REST || gap.lengthSqr() > far * far ? null : gap;
    }
}
