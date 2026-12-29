package net.camacraft.camafy.compat.vs;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The jump of a {@code restart} path ({@link ShipPaths.Mode#RESTART}): the ship goes back to its first node by Valkyrien
 * Skies' teleport, and whoever stood or sat on it stays where they were in the world.
 *
 * <p>What carried them. VS's teleport moves the ship at once and leaves its last tick's place as it was, so VS's drag
 * pass at the end of the tick moved every body it counted as standing on the ship by the whole jump (the ship's move
 * from its last place to its new one, applied where the body was). A player's own client did the same to its player when
 * the new place reached it, and told the server where on the ship the player stood (VS's ship-motion packet), which the
 * server answered by putting the player at that spot of the ship in its new place. A body in one of the ship's seats is
 * a passenger of a block of the ship and goes wherever the ship goes.
 *
 * <p>What is done. When the path reaches its last node the jump waits ({@link #begin}): every player on the ship, in one
 * of its seats or around it is told ({@link ShipPathNet.Release}), their clients let go of the ship and keep letting go
 * of it until they have seen it jump, and each answers; the ship holds at its last node meanwhile. Once every client
 * told has answered (in one game tick in single player, a round trip on a server), or after {@link #WAIT_MAX} ticks,
 * the ship jumps ({@link #release} right before the teleport): every body VS counts as on it is let go of with no
 * hand-off of the ship's motion, every seated rider is taken out of its seat and put where it sat, in the world, and for
 * {@link #GUARD_TICKS} ticks after it a body that VS counts as on the ship again is let go of again.
 *
 * @since 0.1.138
 */
final class ShipPathJump {
    /** Ticks a jump waits for the clients told at most. */
    static final int WAIT_MAX = 40;
    /** Ticks after a jump that the bodies let go of are let go of again should VS take them back. */
    static final int GUARD_TICKS = 20;
    /** How far round the ship's box (sideways, up) a player is told of the jump and a body let go of. */
    static final double AROUND = 3.0, ABOVE = 6.0;

    /** A jump waiting for the clients told. */
    static final class Pending {
        final long shipId;
        final Vec3 to;
        int waited;
        final Set<UUID> told = new HashSet<>();
        final Set<UUID> waiting = new HashSet<>();

        Pending(long shipId, Vec3 to) {
            this.shipId = shipId;
            this.to = to;
        }
    }

    private record Guard(WeakReference<Entity> entity, long shipId, long until) {}

    private static final List<Guard> GUARDS = new ArrayList<>();
    /** For tests: bodies let go of and seated riders put down at jumps, and clients told. */
    static volatile int released, unseated, told, answered;

    private ShipPathJump() {}

    /** The path reached its last node: the players there are told, and the jump waits for their clients. */
    static Pending begin(ServerLevel level, ShipPaths.Path p, ShipRef ref, Vec3 to) {
        Pending pending = new Pending(p.shipId, to);
        tell(level, pending, ref);
        return pending;
    }

    /** Once a game tick while the jump waits: whether it may go now. Players who came near meanwhile are told too. */
    static boolean ready(ServerLevel level, Pending pending, ShipRef ref) {
        pending.waited++;
        if (pending.waited % 5 == 0) tell(level, pending, ref);
        if (!pending.waiting.isEmpty()) {
            // a player who left the level or the server is not waited for
            pending.waiting.removeIf(id -> {
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
                return player == null || player.serverLevel() != level;
            });
        }
        return pending.waiting.isEmpty() || pending.waited >= WAIT_MAX;
    }

    /** A client's answer: held against the jumps waiting for it, nothing else is taken from it. Server thread. */
    static void answered(ServerPlayer player, long shipId) {
        for (ShipPaths.Path p : ShipPaths.all()) {
            Pending pending = p.jump;
            if (pending != null && pending.shipId == shipId && pending.waiting.remove(player.getUUID())) answered++;
        }
    }

    private static void tell(ServerLevel level, Pending pending, ShipRef ref) {
        AABB box = around(ref);
        Vec3 from = ref.position();
        if (from == null) return;
        float radius = box == null ? 16.0F : (float) Math.min(512.0, Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize())));
        for (ServerPlayer player : level.players()) {
            if (pending.told.contains(player.getUUID())) continue;
            boolean near = box != null && box.intersects(player.getBoundingBox());
            if (!near && !ref.equals(ShipEntities.mountedTo(player)) && !on(player, pending.shipId)) continue;
            pending.told.add(player.getUUID());
            if (!ShipPathNet.canTell(player)) continue;
            ShipPathNet.tell(player, new ShipPathNet.Release(pending.shipId, from, pending.to, radius));
            pending.waiting.add(player.getUUID());
            told++;
        }
    }

    /**
     * Right before the teleport: every body VS counts as on the ship is let go of (no hand-off of its motion), every
     * seated rider is put down where it sits, in the world. The bodies are guarded for {@link #GUARD_TICKS} ticks.
     */
    static void release(ServerLevel level, ShipRef ref) {
        long id = ref.id();
        long until = level.getGameTime() + GUARD_TICKS;
        List<Entity> bodies = new ArrayList<>();
        // riders in its seats: a passenger of something in the ship's shipyard (players first: a seated player's place
        // is in the shipyard, so the world box round the ship wouldn't find it)
        for (ServerPlayer player : level.players()) {
            if (ref.equals(ShipEntities.mountedTo(player))) unseat(level, ref, player);
        }
        BoundingBox yard = ref.shipyardBlocks();
        if (yard != null) {
            AABB yardBox = new AABB(yard.minX(), yard.minY(), yard.minZ(), yard.maxX() + 1, yard.maxY() + 1, yard.maxZ() + 1).inflate(2.0);
            for (Entity e : level.getEntities((Entity) null, yardBox, e -> e.isPassenger() && !(e instanceof Player))) {
                if (ref.equals(ShipEntities.mountedTo(e))) unseat(level, ref, e);
            }
        }
        // bodies standing on it
        AABB box = around(ref);
        if (box != null) bodies.addAll(level.getEntities((Entity) null, box, e -> !(e instanceof Player)));
        bodies.addAll(level.players());
        for (Entity e : bodies) {
            boolean wasOn = ShipEntities.letGo(e, id, false);
            if (wasOn && e instanceof ServerPlayer player) AboardPlace.forget(player);
            if (wasOn) released++;
            if (wasOn || box != null && box.intersects(e.getBoundingBox())) GUARDS.add(new Guard(new WeakReference<>(e), id, until));
        }
    }

    /** A seated rider out of its seat, at the place it sat in the world, facing as it did. */
    private static void unseat(ServerLevel level, ShipRef ref, Entity rider) {
        Vec3 at = rider.position();
        if (Ships.inShipyard(level, at.x, at.y, at.z)) {
            Vec3 world = ref.toWorld(at);
            if (world != null) at = world;
        }
        float yaw = rider.getYRot(), pitch = rider.getXRot();
        rider.stopRiding();
        // who gets up aboard is put down on the ship and goes on with it: not here
        ShipEntities.letGo(rider, ref.id(), false);
        if (rider instanceof ServerPlayer player) AboardPlace.forget(player);
        rider.moveTo(at.x, at.y, at.z, yaw, pitch);
        // a player's client is told where it is now (a fake player's connection ignores it)
        if (rider instanceof ServerPlayer player && player.connection != null) player.connection.teleport(at.x, at.y, at.z, yaw, pitch);
        GUARDS.add(new Guard(new WeakReference<>(rider), ref.id(), level.getGameTime() + GUARD_TICKS));
        unseated++;
    }

    /** Once a level tick: the bodies of the last jumps that VS counts as on their ship again are let go of again. */
    static void guard(ServerLevel level) {
        if (GUARDS.isEmpty()) return;
        long now = level.getGameTime();
        for (Iterator<Guard> it = GUARDS.iterator(); it.hasNext(); ) {
            Guard g = it.next();
            Entity e = g.entity().get();
            if (e == null || e.isRemoved()) {
                it.remove();
                continue;
            }
            if (e.level() != level) continue;
            if (now > g.until()) {
                it.remove();
                continue;
            }
            if (on(e, g.shipId())) ShipEntities.letGo(e, g.shipId(), false);
        }
    }

    /** Whether VS counts the body as on this ship: standing on it now or within its carry window (25 ticks). */
    private static boolean on(Entity e, long shipId) {
        ShipRef ship = ShipEntities.standingOn(e, 24);
        return ship != null && ship.id() == shipId;
    }

    static void clear() {
        GUARDS.clear();
    }

    /** The world box round the ship in which bodies may stand on it or come onto it. */
    private static AABB around(ShipRef ref) {
        AABB box = ref.worldAabb();
        return box == null ? null : box.inflate(AROUND, 0.0, AROUND).expandTowards(0.0, ABOVE, 0.0).expandTowards(0.0, -1.0, 0.0);
    }
}
