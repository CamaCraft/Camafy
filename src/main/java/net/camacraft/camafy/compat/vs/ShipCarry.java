package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.gravity.Gravity;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * When Valkyrien Skies carries an entity with a ship ({@code valkyrienSkies.shipCarryFollowsTheDeck}, VS 2.4.11).
 *
 * <p>VS moves an entity with a ship, turning it with the ship too, for 25 ticks after it last counted as standing on
 * the ship. It counts an entity as standing on a ship far too readily: every tick on the client, any entity with a
 * block of a ship in the box half a block round the point 0.2 below its feet, or in the one a block under that, counts
 * as standing on it (a ship's hull sliding past at the height of its feet, a deck up to 1.7 blocks below a player
 * flying over it), and both sides count a body whose box (grown by half a block for a player) meets the ship anywhere
 * while that same loose test finds the ship below. So a player walking beside a moving ship, or flying past one, was
 * picked up and carried along with it, turned with it, and kept being carried for over a second after it was clear;
 * one who walked off a fast spinning deck was swung round with it for 25 ticks instead of flying off.
 *
 * <p>Here two rules decide instead, both sides alike:
 * <ul>
 *   <li><b>Standing on a ship</b> ({@link #standsOn}): VS's counting of an entity as standing on a ship stands only
 *   when a block of that ship holds the entity up: a point a little below its feet (the middle of its box and its
 *   four corners) lies in the collision shape of a ship block, or the entity climbs, or is in a ship's water. A player
 *   flying in creative never stands on anything. Otherwise what VS had before stays (the carry it was in goes on and
 *   ends by the next rule), and a body on the ground is not on any ship.</li>
 *   <li><b>Still over the deck</b> ({@link #overDeck}): a carried entity that didn't stand on the ship this tick is
 *   carried on only while a block of the ship lies within two blocks under it (a jump, a step, a rotor that jitters
 *   its riders up for a tick); once there is none, VS lets go of it in the same pass and hands it the motion the ship
 *   gave it last tick, its own rotation included, so it flies off straight on that momentum.</li>
 * </ul>
 * Left to VS and to the mods that steer it: riders of Gravity Unbound's plating and cores ({@link
 * Gravity#ridesShipField}, {@link Gravity#isAnchored}), weightless bodies (in space nothing brings a floating body
 * back to the deck: VS carrying it is what keeps it there), passengers, and bodies another mod claims the motion of
 * ({@link PhysicsOwnership}: MKW's karts). Mods that hand a released player its deck's momentum (Full Stop) can hear of
 * each release with {@link #addReleaseListener}.
 *
 * @since 0.1.36
 */
public final class ShipCarry {
    /** How far under a carried body's feet (world blocks) a block of its ship keeps it carried. */
    public static final double DECK_REACH = 2.0;
    /** How far (world blocks) from a ship's bounds a body it let go of still counts as having left its deck. */
    private static final double NEAR = 6.0;
    /** Depths (world blocks) under the feet probed for the deck (the last one at the reach). */
    private static final double[] DECK_DEPTHS = {0.1, 0.6, 1.1, 1.6, DECK_REACH};
    /** How far under the feet (world blocks) a ship block's shape must reach to hold the body up. */
    private static final double SUPPORT_DEPTH = 0.08;
    /** Slack (blocks) round a shape's box for the support probe: sideways and up or down. */
    private static final double SIDE_SLACK = 0.05, HEIGHT_SLACK = 0.15;
    /** Inset (blocks) of the probed corners from the box's sides. */
    private static final double INSET = 0.05;

    /** -Dcamafy.shipCarry=false turns the module off for a run (before/after tests). */
    private static volatile boolean forcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.shipCarry"));
    /** -Dcamafy.shipCarrySpin=false: a released body stops turning at once, for a run (A/B tests). */
    private static volatile boolean spinForcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.shipCarrySpin"));
    /** -Dcamafy.decksDontMakeMobsJump=false: VS's own mob jumping on ships, for a run. */
    private static volatile boolean mobJumpForcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.decksDontMakeMobsJump"));
    /** -Dcamafy.carriedStepsTurn=false: VS's own carry of a body's own step, for a run. */
    private static volatile boolean stepTurnForcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.carriedStepsTurn"));
    /** -Dcamafy.spectatorsIgnoreShips=false: ships carry spectators again for a run. */
    private static final boolean SPECTATORS_FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.spectatorsIgnoreShips"));
    /** -Dcamafy.shipCarryGroundOfOthers=false: every body's own ground flag decides again, for a run (A/B tests). */
    private static volatile boolean othersGroundForcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.shipCarryGroundOfOthers"));

    /** -Dcamafy.bodiesAboardHoldEachOther=false: bodies that touch throw each other off a ship again, for a run (A/B tests). */
    private static volatile boolean bodiesForcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.bodiesAboardHoldEachOther"));

    /** -Dcamafy.shipCarryByTheClientsWord=false: the server judges by its own copy of a player again, for a run (A/B tests). */
    private static volatile boolean wordForcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.shipCarryByTheClientsWord"));

    /** A body VS let go of because it left the deck: its ship and the motion it was handed (world, blocks a tick). */
    public record Released(Entity entity, long shipId, Vec3 momentum) {}

    private static final List<Consumer<Released>> LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile int rejectedStands, releasedOffDeck, spinsStarted, deckJumpsRefused, keptAgainstBodies;

    private ShipCarry() {}

    /** Whether the module acts: its switch, Valkyrien Skies, and not turned off for the run. */
    public static boolean enabled() {
        return !forcedOff && Ships.available() && CamafyConfig.shipCarryFollowsTheDeck();
    }

    /** For tests: turns the module off (true) or back to its switch (false) for the rest of the session. */
    public static void forceOff(boolean off) {
        forcedOff = off;
    }

    /**
     * Whether a body a turning ship lets go of keeps the turn the ship gave it ({@code valkyrienSkies.shipCarryKeepsTheSpin}):
     * its facing goes on turning at the ship's rate for {@link #spinTicks} ticks after the release, easing out over the
     * last few, until it lands, swims, climbs, glides or is carried again. Its own switch: it holds with
     * {@code shipCarryFollowsTheDeck} off too (Full Stop's jump release hands the body over the same way).
     *
     * @since 0.1.43
     */
    public static boolean keepsTheSpin() {
        return !spinForcedOff && Ships.available() && CamafyConfig.shipCarryKeepsTheSpin();
    }

    /** For tests: the spin off (true) or back to its switch (false). */
    public static void forceSpinOff(boolean off) {
        spinForcedOff = off;
    }

    /** Ticks a released body keeps the ship's turn ({@code valkyrienSkies.shipCarrySpinTicks}; 0: until it lands). @since 0.1.43 */
    public static int spinTicks() {
        return CamafyConfig.shipCarrySpinTicks();
    }

    /**
     * Whether a mob's movement control jumps out of a ship block only when its feet really are inside one
     * ({@code valkyrienSkies.decksDontMakeMobsJump}): VS 2.4.11 reads the ship's block shape at the mob's whole world block
     * position, which lies inside the deck the mob stands on whenever the deck's top isn't at a whole world height, and
     * vanilla then jumps to get out of it, every few ticks, as long as the mob walks.
     *
     * @since 0.1.43
     */
    public static boolean decksDontMakeMobsJump() {
        return !mobJumpForcedOff && Ships.available() && CamafyConfig.decksDontMakeMobsJump();
    }

    /** For the tests: log every deck jump the rule judges, with its numbers. */
    public static volatile boolean debugDeckJumps;

    /**
     * Whether a carried body's own step of the tick is turned with the deck ({@code valkyrienSkies.carriedStepsTurnWithTheDeck}):
     * VS 2.4.11 carries a body by the deck's motion where the body was at the start of the tick and adds it to where the
     * body is now, so the step it took itself is left unturned (a walk on a spinning deck pulled sideways, the view
     * stepping at every tick). The speed the step leaves for the next one turns too while the body is on the deck. Its own
     * switch; it holds with {@code shipCarryFollowsTheDeck} off too.
     *
     * @since 0.1.43
     */
    public static boolean stepsTurnWithTheDeck() {
        return !stepTurnForcedOff && Ships.available() && CamafyConfig.carriedStepsTurnWithTheDeck();
    }

    /** For tests: VS's own step carry (true) or the rule (false). */
    public static void forceStepTurnOff(boolean off) {
        stepTurnForcedOff = off;
    }

    private static volatile int stepsTurned;

    /** Carried steps turned with their deck (for tests). @since 0.1.43 */
    public static int stepsTurned() {
        return stepsTurned;
    }

    /** Called by the VS glue as it turns a carried step. */
    public static void noteStepTurned() {
        stepsTurned++;
    }

    /**
     * Whether something stands in {@code entity}'s way higher than it can step, toward {@code (dirX, dirZ)} (world): a
     * point just ahead of its box at the height of its step and a little over lies in a ship block's collision shape
     * (judged in the ship's own frame) or a world block's. For {@link #decksDontMakeMobsJump}: a mob on a deck jumps for a
     * path node a step up only when there is something to climb.
     *
     * @since 0.1.43
     */
    public static boolean blockedAhead(Entity entity, double dirX, double dirZ, double step) {
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (!(len > 1.0e-6)) return true;
        dirX /= len;
        dirZ /= len;
        Level level = entity.level();
        AABB bb = entity.getBoundingBox();
        double half = (bb.maxX - bb.minX) * 0.5;
        double cx = (bb.minX + bb.maxX) * 0.5, cz = (bb.minZ + bb.maxZ) * 0.5;
        LoadedBlocks reader = new LoadedBlocks(level);
        List<ShipRef> ships = Ships.intersecting(level, bb.inflate(1.5));
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (double ahead : new double[]{half + 0.1, half + 0.45}) {
            for (double up : new double[]{step + 0.05, Math.max(step + 0.05, 0.9)}) {
                double x = cx + dirX * ahead, y = bb.minY + up, z = cz + dirZ * ahead;
                cell.set(floor(x), floor(y), floor(z));
                BlockState world = level.getBlockState(cell);
                if (!world.isAir() && inside(world.getCollisionShape(level, cell), x - cell.getX(), y - cell.getY(), z - cell.getZ())) return true;
                for (ShipRef ship : ships) {
                    Matrix4d toShip = ship.worldToShip(ShipRef.Pose.TICK);
                    if (toShip == null) continue;
                    p.set(x, y, z);
                    toShip.transformPosition(p);
                    if (!p.isFinite()) continue;
                    cell.set(floor(p.x), floor(p.y), floor(p.z));
                    BlockState state = reader.get(cell);
                    if (state.isAir()) continue;
                    if (inside(state.getCollisionShape(level, cell), p.x - cell.getX(), p.y - cell.getY(), p.z - cell.getZ())) return true;
                }
            }
        }
        return false;
    }

    private static boolean inside(VoxelShape shape, double lx, double ly, double lz) {
        if (shape.isEmpty()) return false;
        for (AABB box : shape.toAabbs()) {
            if (lx >= box.minX && lx <= box.maxX && ly >= box.minY && ly <= box.maxY && lz >= box.minZ && lz <= box.maxZ) return true;
        }
        return false;
    }

    /** For tests: VS's own mob jumping (true) or the rule (false). */
    public static void forceMobJumpOff(boolean off) {
        mobJumpForcedOff = off;
    }

    /**
     * Hears of every body VS lets go of because it left the deck (both sides; on the client the bodies it simulates,
     * the local player above all). Called on the level's thread, right before VS hands the body its momentum.
     */
    public static void addReleaseListener(Consumer<Released> listener) {
        LISTENERS.add(listener);
    }

    /** Times VS's counting of a body as standing on a ship was refused (for tests). */
    public static int rejectedStands() {
        return rejectedStands;
    }

    /** Bodies let go of because they left the deck (for tests). */
    public static int releasedOffDeck() {
        return releasedOffDeck;
    }

    /** Bodies that kept a ship's turn on release (for tests). @since 0.1.43 */
    public static int spinsStarted() {
        return spinsStarted;
    }

    /** Called by the VS glue as a released body is given the ship's turn. */
    public static void noteSpinStarted() {
        spinsStarted++;
    }

    /** Jumps a mob's movement control wanted out of a ship block its feet weren't in (for the tests). @since 0.1.43 */
    public static int deckJumpsRefused() {
        return deckJumpsRefused;
    }

    /** Called by the mixin as it refuses such a jump. */
    public static void noteDeckJumpRefused() {
        deckJumpsRefused++;
    }

    /**
     * Whether the feet of {@code entity} are inside a ship block's collision shape, judged in the ship's own frame: the
     * point at the bottom middle of its box, in the shipyard cell it falls in, lies below the top of that cell's shape.
     * Feet resting on a deck's top (or a slab's) are not inside it. For {@link #decksDontMakeMobsJump}.
     *
     * @since 0.1.43
     */
    public static boolean feetInsideShipBlock(Entity entity) {
        Level level = entity.level();
        AABB bb = entity.getBoundingBox();
        LoadedBlocks reader = new LoadedBlocks(level);
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (ShipRef ship : Ships.intersecting(level, bb.inflate(0.5))) {
            Matrix4d toShip = ship.worldToShip(ShipRef.Pose.TICK);
            if (toShip == null) continue;
            p.set((bb.minX + bb.maxX) * 0.5, bb.minY, (bb.minZ + bb.maxZ) * 0.5);
            toShip.transformPosition(p);
            if (!p.isFinite()) continue;
            cell.set(floor(p.x), floor(p.y), floor(p.z));
            BlockState state = reader.get(cell);
            if (state.isAir()) continue;
            VoxelShape shape = state.getCollisionShape(level, cell);
            if (shape.isEmpty()) continue;
            double top = shape.max(net.minecraft.core.Direction.Axis.Y);
            if (debugDeckJumps) {
                net.camacraft.camafy.Camafy.LOGGER.info("[Camafy deck jump] {} feet {} in ship {} cell {} {} top {}: {}", entity.getType().toShortString(),
                        String.format(java.util.Locale.ROOT, "%.3f", bb.minY), ship.id(), cell.toShortString(), state.getBlock(), top,
                        p.y - cell.getY() < top - 0.03 ? "inside" : "on it");
            }
            if (p.y - cell.getY() < top - 0.03) return true;
        }
        return false;
    }

    /**
     * Whether ships leave {@code entity} alone entirely ({@code valkyrienSkies.shipsIgnoreSpectators}): a player in
     * spectator mode is never counted as standing on a ship, never carried and never turned with one (VS 2.4.11 counted a
     * spectator over or beside a ship as standing on it and dragged it along). Both sides; its own switch, so it holds
     * with {@code shipCarryFollowsTheDeck} off too.
     *
     * @since 0.1.37
     */
    public static boolean ignoresShips(Entity entity) {
        return entity.isSpectator() && !SPECTATORS_FORCED_OFF && Ships.available() && CamafyConfig.shipsIgnoreSpectators();
    }

    /**
     * Whether {@code entity} glides on an elytra: it stands on no ship and no ship carries it (VS counted a glider that
     * touched a ship's slime deck or wall as standing on it, and its client then told the server the player was on the
     * ground, which ends a glide).
     *
     * @since 0.1.37
     */
    public static boolean gliding(Entity entity) {
        return entity instanceof net.minecraft.world.entity.LivingEntity living && living.isFallFlying();
    }

    /** Whether these rules leave {@code entity} to VS and to the mods that steer it. */
    public static boolean leftAlone(Entity entity) {
        return Gravity.ridesShipField(entity) || Gravity.isAnchored(entity) || steeredElsewhere(entity);
    }

    /** {@link #leftAlone} without the bodies a gravity field or its boots hold to a surface: a seat, a mod's own motion, no gravity. */
    public static boolean steeredElsewhere(Entity entity) {
        if (entity.isPassenger() || entity.isSpectator()) return true;
        if (Gravity.isWeightless(entity)) return true;
        return PhysicsOwnership.any() && PhysicsOwnership.claimed(entity, PhysicsAspect.MOTION);
    }

    /**
     * Whether a block of {@code ship} holds {@code entity} up now: a point {@value #SUPPORT_DEPTH} blocks under its
     * feet (the middle of its box and four inset corners) lies in a ship block's collision shape (or within a little of
     * its top), or the entity climbs, or stands in water held in the ship. Never for a player flying, nor for a body gliding
     * on an elytra (one that bounces off a ship's slime or brushes a hull flies on: counted as standing, VS told the
     * server it was on the ground and the glide ended; since 0.1.37). The ship is taken
     * as it stands this tick and as it stood last tick: VS gives a ship its new pose first and carries the bodies on it
     * after that, so whoever asks in between finds them on last tick's pose, and everybody else on this tick's.
     */
    public static boolean standsOn(Entity entity, @Nullable ShipRef ship) {
        return standsOn(entity, entity.getBoundingBox(), ship);
    }

    /** {@link #standsOn(Entity, ShipRef)} with the entity's box at {@code box}: where its move began, for example. @since 0.1.170 */
    public static boolean standsOn(Entity entity, AABB box, @Nullable ShipRef ship) {
        if (entity instanceof Player p && p.getAbilities().flying) return false;
        if (gliding(entity)) return false;
        if (ship == null) return false;
        if (entity instanceof net.minecraft.world.entity.LivingEntity living && living.onClimbable()) return true;
        Matrix4d now = ship.worldToShip(ShipRef.Pose.TICK);
        if (now == null) return true; // nothing known to judge by: VS's own word
        if (standsOn(entity, box, now)) return true;
        Matrix4d before = ship.worldToShip(ShipRef.Pose.PREV_TICK);
        return before != null && standsOn(entity, box, before);
    }

    /**
     * Whether {@code entity} is on the ground as these rules judge it (a body whose stand on a ship was refused is put on no
     * ship when it is on the ground, and keeps its carry when it is in the air: a jump on the deck). A body this side moves
     * itself says so itself. One whose moves come from elsewhere (on a client every body it doesn't control: other players,
     * mobs; on a server the players) has no ground flag of this side's: Valkyrien Skies' packets for a body a ship carries
     * hold none, so a watching client keeps the flag of the last ordinary move packet, from before the body boarded (on the
     * ground), and VS's client tells its server that a player it carries is on the ground in every packet. Such a body is on
     * the ground where a world block holds it up. (Judged by the flag, a player or a mob jumping on a deck was taken off its
     * ship on every watching client for most of the jump, so the others saw it stay on the deck; the server took a player
     * off for the ticks it rose past a hull.)
     *
     * @since 0.1.158
     */
    public static boolean onGround(Entity entity) {
        if (othersGroundForcedOff || simulatedHere(entity)) return entity.onGround();
        return onWorldGround(entity);
    }

    /** For tests: every body's own flag (true) or the rule (false), for the rest of the session. @since 0.1.158 */
    public static void forceOthersGroundOff(boolean off) {
        othersGroundForcedOff = off;
    }

    /**
     * Whether this side moves {@code entity} itself: on a client the local player and what it controls, on a server every
     * body but the players, whose moves come from their clients.
     *
     * @since 0.1.158
     */
    public static boolean simulatedHere(Entity entity) {
        if (entity.level().isClientSide) return entity.isControlledByLocalInstance() || entity instanceof Player p && p.isLocalPlayer();
        return !(entity instanceof Player) || entity instanceof net.minecraftforge.common.util.FakePlayer;
    }

    /** Whether a world block (not a ship's) holds {@code entity} up: a point a little under its feet lies in its shape. */
    private static boolean onWorldGround(Entity entity) {
        Level level = entity.level();
        LoadedBlocks reader = new LoadedBlocks(level);
        AABB bb = entity.getBoundingBox();
        double[] xs = probeXs(bb), zs = probeZs(bb);
        Vector3d down = new Vector3d(0.0, -1.0, 0.0);
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int i = 0; i < xs.length; i++) {
            p.set(xs[i], bb.minY - SUPPORT_DEPTH, zs[i]);
            if (holds(level, reader, cell, p, down, 0) || holds(level, reader, cell, p, down, 1)) return true;
        }
        return false;
    }

    private static boolean standsOn(Entity entity, AABB bb, Matrix4d worldToShip) {
        Level level = entity.level();
        Vector3d down = worldToShip.transformDirection(new Vector3d(0.0, -1.0, 0.0));
        if (!down.isFinite() || down.lengthSquared() < 1.0e-12) return true;
        LoadedBlocks reader = new LoadedBlocks(level);
        double[] xs = probeXs(bb), zs = probeZs(bb);
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int i = 0; i < xs.length; i++) {
            p.set(xs[i], bb.minY, zs[i]);
            worldToShip.transformPosition(p);
            if (!p.isFinite()) return true;
            // a ship's water the feet stand in
            cell.set(floor(p.x), floor(p.y), floor(p.z));
            if (!reader.get(cell).getFluidState().isEmpty()) return true;
            p.fma(SUPPORT_DEPTH, down);
            if (holds(level, reader, cell, p, down, 0)) return true;
            // a shape taller than its block (a fence, a wall) holds the feet up from the cell under the one they are in
            if (holds(level, reader, cell, p, down, 1)) return true;
        }
        return false;
    }

    /**
     * Whether a block of {@code ship} lies within {@value #DECK_REACH} blocks under {@code entity}'s feet, as the ship
     * stood last tick: when VS's drag pass runs (the end of a tick, both sides) a carried body stands where last tick's
     * drag put it, in last tick's pose. (Testing this tick's pose too kept a body that walked off a fast spinning deck
     * carried while the deck's corners swept under it.)
     */
    public static boolean overDeck(Entity entity, ShipRef ship) {
        Matrix4d before = ship.worldToShip(ShipRef.Pose.PREV_TICK);
        if (before == null) return true; // nothing known to judge by: VS carries on
        net.minecraft.world.level.levelgen.structure.BoundingBox blocks = ship.shipyardBlocks();
        if (blocks == null) return false; // a ship with no blocks holds nothing up
        return overDeck(entity, before, blocks);
    }

    private static boolean overDeck(Entity entity, Matrix4d worldToShip, net.minecraft.world.level.levelgen.structure.BoundingBox blocks) {
        LoadedBlocks reader = new LoadedBlocks(entity.level());
        AABB bb = entity.getBoundingBox();
        double[] xs = probeXs(bb), zs = probeZs(bb);
        Vector3d p = new Vector3d();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (int i = 0; i < xs.length; i++) {
            for (double depth : DECK_DEPTHS) {
                p.set(xs[i], bb.minY - depth, zs[i]);
                worldToShip.transformPosition(p);
                if (!p.isFinite()) return true;
                cell.set(floor(p.x), floor(p.y), floor(p.z));
                if (!blocks.isInside(cell)) continue;
                BlockState state = reader.get(cell);
                if (!state.isAir()) return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code entity} is still by {@code ship}: its box within {@value #NEAR} blocks of the ship's world bounds.
     * A carried body that left the deck by walking, jumping or being knocked off is; one teleported away isn't, and is
     * let go of without the ship's motion.
     */
    public static boolean nearShip(Entity entity, ShipRef ship) {
        return nearShip(entity, ship, 0.0);
    }

    /**
     * The same where the ship has moved on by {@code moved} blocks since the body was where it is: over the stern of a fast
     * ship that alone is more than {@value #NEAR} blocks.
     *
     * @since 0.1.170
     */
    public static boolean nearShip(Entity entity, ShipRef ship, double moved) {
        AABB bounds = ship.worldAabb();
        return bounds == null || bounds.inflate(NEAR + (Double.isFinite(moved) ? moved : 0.0)).intersects(entity.getBoundingBox());
    }

    /**
     * Whether a body on a ship stays on it when another body stops it. VS 2.4.11 takes whatever stops a body for the
     * world's ground, a boat it stands on or somebody on top of it too, and lets go of it with the ship's speed.
     *
     * @since 0.1.170
     */
    public static boolean bodiesAboardHoldEachOther() {
        return !bodiesForcedOff && enabled();
    }

    /** For tests: VS's own rule (true) or this one (false). @since 0.1.170 */
    public static void forceBodiesOff(boolean off) {
        bodiesForcedOff = off;
    }

    /**
     * Whether a player is aboard a ship on the server for as long as their client says so. The server has a player where
     * the client was when it sent its last move: over a slow connection that is blocks behind a fast ship, with no deck
     * under it, and the player counted as gone while they stood on it.
     *
     * @since 0.1.170
     */
    public static boolean goesByTheClientsWord() {
        return !wordForcedOff && enabled();
    }

    /** For tests: the server's own copy decides (true) or this rule (false). @since 0.1.170 */
    public static void forceWordOff(boolean off) {
        wordForcedOff = off;
    }

    /** Whether a world block (not a ship's) touches {@code entity}'s box. @since 0.1.170 */
    public static boolean touchesWorldBlock(Entity entity) {
        return entity.level().getBlockCollisions(entity, entity.getBoundingBox().inflate(1.0e-3)).iterator().hasNext();
    }

    /** Times a body kept its ship though another body had stopped it (for tests). @since 0.1.170 */
    public static int keptAgainstBodies() {
        return keptAgainstBodies;
    }

    /** Called by the VS glue as it gives a body its ship back. */
    public static void noteKeptAgainstBody() {
        keptAgainstBodies++;
    }

    /** Called by the VS glue when it refused a stand (counted for tests). */
    public static void noteRejectedStand() {
        rejectedStands++;
    }

    /** Called by the VS glue as it lets go of a body that left the deck. */
    public static void released(Entity entity, long shipId, Vec3 momentum) {
        releasedOffDeck++;
        if (LISTENERS.isEmpty()) return;
        Released r = new Released(entity, shipId, momentum);
        for (Consumer<Released> l : LISTENERS) {
            try {
                l.accept(r);
            } catch (Throwable t) {
                net.camacraft.camafy.Camafy.LOGGER.warn("Camafy: a ship-carry release listener failed: {}", t.toString());
            }
        }
    }

    /**
     * Whether the point {@code p} (ship space) lies in or just on the collision shape of the block {@code below} cells
     * under the cell it is in, along the ship axis nearest the world's down.
     */
    private static boolean holds(Level level, LoadedBlocks reader, BlockPos.MutableBlockPos cell, Vector3d p, Vector3d down,
                                 int below) {
        int cx = floor(p.x), cy = floor(p.y), cz = floor(p.z);
        if (below != 0) {
            double ax = Math.abs(down.x), ay = Math.abs(down.y), az = Math.abs(down.z);
            if (ay >= ax && ay >= az) cy += below * (int) Math.signum(down.y);
            else if (ax >= az) cx += below * (int) Math.signum(down.x);
            else cz += below * (int) Math.signum(down.z);
        }
        cell.set(cx, cy, cz);
        BlockState state = reader.get(cell);
        if (state.isAir()) return false;
        VoxelShape shape = state.getCollisionShape(level, cell);
        if (shape.isEmpty()) return false;
        double lx = p.x - cx, ly = p.y - cy, lz = p.z - cz;
        for (AABB box : shape.toAabbs()) {
            if (lx >= box.minX - SIDE_SLACK && lx <= box.maxX + SIDE_SLACK
                    && lz >= box.minZ - SIDE_SLACK && lz <= box.maxZ + SIDE_SLACK
                    && ly >= box.minY - HEIGHT_SLACK && ly <= box.maxY + HEIGHT_SLACK) {
                return true;
            }
        }
        return false;
    }

    private static double[] probeXs(AABB bb) {
        double ix = Math.min(INSET, (bb.maxX - bb.minX) * 0.25);
        return new double[]{(bb.minX + bb.maxX) * 0.5, bb.minX + ix, bb.minX + ix, bb.maxX - ix, bb.maxX - ix};
    }

    private static double[] probeZs(AABB bb) {
        double iz = Math.min(INSET, (bb.maxZ - bb.minZ) * 0.25);
        return new double[]{(bb.minZ + bb.maxZ) * 0.5, bb.minZ + iz, bb.maxZ - iz, bb.minZ + iz, bb.maxZ - iz};
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
