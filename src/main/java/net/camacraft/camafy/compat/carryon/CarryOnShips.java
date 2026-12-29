package net.camacraft.camafy.compat.carryon;

import net.camacraft.camafy.compat.vs.ReachAboard;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Carry On 2.1.6 and later on Valkyrien Skies ships (patch {@code carryon_on_ships}). Carry On knows nothing of ships:
 * <ul>
 * <li>On a fast ship what lies at a player's feet was too far away: the server has a player where its ship was a moment ago
 * ({@link ReachAboard}).</li>
 * <li>A chest set down on a turned ship faced where it would have on the ground. Its player now looks as seen from the ship.</li>
 * <li>A chest could be set down right inside somebody on the deck.</li>
 * <li>Whoever is hit or dies drops what they carry beside them. Aboard, that was the air the ship was flying through: a chest
 * stayed hanging there, or stood in the ship's way inside its hull, and a mob fell behind. Both now stay on the ship. A
 * chest is set there only where its player may build, else it is dropped as an item, and the sea outside a hull puts no
 * water into it.</li>
 * </ul>
 * Setting down a mob needs nothing: Valkyrien Skies takes one that appears among a ship's blocks onto its deck.
 *
 * @since 0.1.170
 */
public final class CarryOnShips {
    public static final String PATCH = "carryon_on_ships";
    /** How long after its last step on a deck a player still belongs to it, in ticks (as long as Valkyrien Skies carries it). */
    private static final int ABOARD_TICKS = 25;
    /** How far from a player, in blocks, a place aboard is looked for. */
    private static final int AROUND = 6;
    /** How far a body may stand in a block that is set down (as Valkyrien Skies has it for the player who places one). */
    private static final double TOUCH = 0.1;

    private CarryOnShips() {}

    private static boolean on() {
        return Patches.isOn(PATCH) && Ships.available();
    }

    /** The square of the distance from a player to what it wants to pick up, from where it stands on its ship. */
    public static double distanceSqr(ServerPlayer player, Vec3 to) {
        double far = player.distanceToSqr(to);
        Vec3 behind = on() ? ReachAboard.behind(player) : null;
        return behind == null ? far : Math.min(far, player.position().add(behind).distanceToSqr(Ships.toWorld(player.level(), to)));
    }

    /** How the block is set down: turned by the look of its player, as seen from the ship it comes on. */
    @Nullable
    public static BlockState placed(Block block, BlockPlaceContext context) {
        Player player = context.getPlayer();
        if (player == null || !on()) return block.getStateForPlacement(context);
        ShipRef ship = Ships.managing(context.getLevel(), context.getClickedPos());
        Vec3 at = ship == null ? null : ship.toShip(context.getClickLocation());
        BlockPos pos = context.getClickedPos();
        if (at == null && player instanceof ServerPlayer carrier && context.getClickLocation().equals(Vec3.atCenterOf(player.blockPosition()))) {
            // let go of, not set down: Carry On names the block of the world its player is in
            Place place = aboard(carrier);
            if (place != null) {
                pos = BlockPos.containing(place.at());
                at = Vec3.atCenterOf(pos);
            }
        }
        if (at == null) return block.getStateForPlacement(context);
        BlockHitResult aboard = new BlockHitResult(at, context.getClickedFace(), pos, context.isInside());
        return Ships.inShipFrame(player, pos, () -> block.getStateForPlacement(new BlockPlaceContext(player, context.getHand(), context.getItemInHand(), aboard)));
    }

    /** Whether nobody stands where the block comes: the game looks for the bodies of a ship's crew among its blocks. */
    public static boolean unobstructed(Level level, BlockState state, BlockPos pos, CollisionContext context) {
        if (!level.isUnobstructed(state, pos, context)) return false;
        ShipRef ship = on() ? Ships.managing(level, pos) : null;
        VoxelShape shape = ship == null ? null : state.getCollisionShape(level, pos, context);
        if (shape == null || shape.isEmpty()) return true;
        AABB block = shape.bounds().move(pos), around = ship.shipBoxToWorld(block);
        if (around == null) return true;
        double reach = 1.0 + ReachAboard.MOST_TICKS * ship.travelPerTick(around.getCenter());
        for (Entity body : level.getEntities((Entity) null, around.inflate(reach), e -> e.blocksBuilding && !e.isRemoved() && !e.isSpectator())) {
            Vec3 behind = body instanceof ServerPlayer player ? ReachAboard.behind(player) : null;
            AABB box = behind == null ? body.getBoundingBox() : body.getBoundingBox().move(behind);
            if (meet(ship, block, box.deflate(TOUCH))) return false;
        }
        return true;
    }

    /** Where a carried block can go when its player lets go of it, the nearest first; null where the player is on no ship. */
    @Nullable
    public static List<BlockPos> spots(ServerPlayer player) {
        Place place = aboard(player);
        return place == null ? null : spots(player.level(), place.at());
    }

    private static List<BlockPos> spots(Level level, Vec3 round) {
        BlockPos middle = BlockPos.containing(round);
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-AROUND, -AROUND, -AROUND), middle.offset(AROUND, AROUND, AROUND))) {
            if (!level.isOutsideBuildHeight(pos) && rests(level, pos)) spots.add(pos.immutable());
        }
        spots.sort(Comparator.comparingDouble(pos -> pos.distToCenterSqr(round)));
        return spots;
    }

    /** Whether a player may leave a block at {@code pos}: aboard a ship its protection is asked, as for any block set there. */
    public static boolean mayLeave(ServerPlayer player, BlockPos pos) {
        Level level = player.level();
        if (!on() || Ships.managing(level, pos) == null) return true;
        return !MinecraftForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(level.dimension(), level, pos), level.getBlockState(pos.below()), player));
    }

    /** What was carried and fits nowhere falls onto the ship its player is on, from among its blocks. */
    public static void ontoTheShip(Entity item, ServerPlayer player) {
        Place place = aboard(player);
        if (place != null) item.setPos(place.at());
    }

    /** The same for a carried mob, among the ship's blocks: Valkyrien Skies takes it to the deck from there. */
    @Nullable
    public static Vec3 spot(Entity carried, ServerPlayer player) {
        Place place = aboard(player);
        if (place == null) return null;
        Level level = player.level();
        EntityDimensions size = carried.getDimensions(carried.getPose());
        if (level.noCollision(carried, size.makeBoundingBox(place.at()))) return place.at();
        for (BlockPos pos : spots(level, place.at())) {
            Vec3 at = Vec3.atBottomCenterOf(pos);
            if (level.noCollision(carried, size.makeBoundingBox(at))) return at;
        }
        return place.at();
    }

    /** A block put there touches another one: nothing is left hanging loose over the deck. */
    private static boolean rests(Level level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            if (!level.getBlockState(pos.relative(side)).canBeReplaced()) return true;
        }
        return false;
    }

    private record Place(ShipRef ship, Vec3 at) {}

    /** The ship a player is on, and where on it. */
    @Nullable
    private static Place aboard(ServerPlayer player) {
        ShipRef ship = on() ? ShipEntities.aboard(player, ABOARD_TICKS) : null;
        if (ship == null) return null;
        ShipRef stood = ShipEntities.standingOn(player, ABOARD_TICKS);
        Vec3 at = stood != null && stood.id() == ship.id() ? ShipEntities.reportedOnShip(player) : null;
        if (at == null) at = ship.toShip(player.position());
        return at == null ? null : new Place(ship, at);
    }

    /** Whether a box of the ship and one of the world meet. */
    private static boolean meet(ShipRef ship, AABB onShip, AABB inWorld) {
        Vec3 middle = ship.toWorld(onShip.getCenter()), x = ship.dirToWorld(new Vec3(1, 0, 0)), y = ship.dirToWorld(new Vec3(0, 1, 0)),
                z = ship.dirToWorld(new Vec3(0, 0, 1));
        if (middle == null || x == null || y == null || z == null) return false;
        double half = ship.scale() / 2;
        Vec3 other = inWorld.getCenter();
        return Intersectiond.testObOb(vector(middle), vector(x), vector(y), vector(z),
                new Vector3d(onShip.getXsize() * half, onShip.getYsize() * half, onShip.getZsize() * half),
                vector(other), new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, 1),
                new Vector3d(inWorld.getXsize() / 2, inWorld.getYsize() / 2, inWorld.getZsize() / 2));
    }

    private static Vector3d vector(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }
}
