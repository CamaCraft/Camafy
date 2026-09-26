package net.camacraft.camafy.compat.vs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * A ship block a world box is touching, from {@link ShipRef#contacts} or {@link Ships#contacts}.
 *
 * @param ship   the ship the block belongs to
 * @param pos    the block, in ship space (look it up in the level as usual)
 * @param face   the block face the box came in through, in ship space
 * @param normal that face's outward normal in world space (unit), pointing from the block
 *               towards the box: the direction to push the box out
 * @param depth  how far the box reaches past that face, in ship-space blocks
 */
public record ShipContact(ShipRef ship, BlockPos pos, Direction face, Vec3 normal, double depth) {
}
