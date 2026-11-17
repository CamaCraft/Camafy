package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Hanging things on a turning ship (0.1.112, patch {@code vs_hanging_entities}). Every 100 ticks an item frame, a painting or
 * any other hanging entity asks {@code survives()}: no collision, a solid block behind it, and no other hanging entity in its
 * box ({@code level.getEntities(this, box, hanging)}). Valkyrien Skies answers that last search in the world, at the ship's
 * pose, with the box of the turned box (its {@code get_entities} mixin moves the box out of the shipyard), and at a roll or
 * a yaw that is not a right angle that grown box reaches the frames beside it: a row of frames on a turning ship popped off
 * one after another (harness {@code ll_frame_turn}, VS 2.4.11: 60 failed checks over 40 angles, 12 of 14 dropped).
 *
 * <p>When vanilla's answer is no for an entity in the shipyard, this asks vanilla's rule again with the overlap judged as
 * vanilla means it, on the entities' own boxes in the shipyard, where nothing turns. The other parts stay vanilla's: a frame
 * whose block is gone still drops. Called from {@code mixin.vs.HangingEntityShipyardMixin} and
 * {@code mixin.vs.ItemFrameShipyardMixin}.
 */
public final class ShipyardHanging {
    public static final String PATCH = "vs_hanging_entities";

    private ShipyardHanging() {}

    /** Whether a hanging entity vanilla turned down may stay: it hangs in a ship's shipyard and passes vanilla's rule there. */
    public static boolean survivesInShipyard(HangingEntity self) {
        if (!Patches.isOn(PATCH) || !Ships.available()) return false;
        Level level = self.level();
        if (level == null || !Ships.inShipyard(level, self.getPos())) return false;
        if (!level.noCollision(self)) return false;
        if (!supported(self, level)) return false;
        return !overlapsInShipyard(self, level);
    }

    /** Vanilla's support test: an item frame's one block (a diode too on a side), else every block the entity covers. */
    private static boolean supported(HangingEntity self, Level level) {
        Direction facing = self.getDirection();
        BlockPos behind = self.getPos().relative(facing.getOpposite());
        if (self instanceof ItemFrame) {
            BlockState state = level.getBlockState(behind);
            return state.isSolid() || facing.getAxis().isHorizontal() && DiodeBlock.isDiode(state);
        }
        int width = Math.max(1, self.getWidth() / 16);
        int height = Math.max(1, self.getHeight() / 16);
        Direction along = facing.getCounterClockWise();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int k = 0; k < width; k++) {
            for (int l = 0; l < height; l++) {
                int dx = (width - 1) / -2;
                int dy = (height - 1) / -2;
                at.set(behind).move(along, k + dx).move(Direction.UP, l + dy);
                BlockState state = level.getBlockState(at);
                if (!state.isSolid() && !DiodeBlock.isDiode(state)) return false;
            }
        }
        return true;
    }

    /**
     * Whether another hanging entity's own box meets this one's. The world search Valkyrien Skies answers is a superset of
     * the true neighbours (their images in the world overlap where the boxes do in the shipyard), so its results are kept
     * only where the boxes meet as they are: in the shipyard for the ship's own, nowhere for the world's.
     */
    private static boolean overlapsInShipyard(HangingEntity self, Level level) {
        AABB box = self.getBoundingBox();
        List<Entity> found = level.getEntities(self, box, e -> e instanceof HangingEntity);
        for (Entity other : found) {
            if (other != self && other.getBoundingBox().intersects(box)) return true;
        }
        return false;
    }
}
