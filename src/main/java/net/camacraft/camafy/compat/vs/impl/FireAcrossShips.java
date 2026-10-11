package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Fire between ships and the world ({@code valkyrienSkies.fireSpreadsAcrossShips}, since 0.1.36): where a fire block's
 * cell lies in the other frames round it, for {@code mixin.vs.FireBlockShipSpreadMixin}, which runs vanilla's own
 * spread from there in place of Valkyrien Skies 2.4.11's (VS's {@code FireMixin} at {@code FireBlock.tick}'s tail).
 *
 * <p>What VS 2.4.11 did wrong, read from its source: its spread ran at the tail of the tick, which a fire whose
 * {@code doFireTick} is off still reaches, so it spread with the gamerule off; it looked for other ships round the fire's
 * own shipyard position rather than its place in the world, so a fire on a ship never reached another ship; and it
 * burned the fire's own neighbours a second time instead of the other frame's.
 */
public final class FireAcrossShips {
    /** How far (blocks) round a fire's place in the world other ships are looked for (VS's own reach). */
    static final double REACH = 3.0;

    private FireAcrossShips() {}

    /** Whether the module is on (its switch). */
    public static boolean enabled() {
        return CamafyConfig.fireSpreadsAcrossShips();
    }

    /**
     * The fire block at {@code pos}'s cell in every other frame near it: in the world for a fire on a ship (and in any
     * other ship there), in each ship whose box comes within {@link #REACH} of a fire in the world. Empty when no ship is
     * near. Cells, not points: the frame's block the fire's centre falls in.
     */
    public static List<BlockPos> otherFrames(Level level, BlockPos pos) {
        Vec3 centre = Vec3.atCenterOf(pos);
        ShipRef self = Ships.inShipyard(level, pos) ? Ships.managing(level, pos) : null;
        Vec3 world = self == null ? centre : self.toWorld(centre);
        if (world == null) return List.of();
        List<BlockPos> out = new ArrayList<>(2);
        if (self != null) out.add(BlockPos.containing(world));
        for (ShipRef ship : Ships.intersecting(level, new AABB(world, world).inflate(REACH))) {
            if (self != null && ship.id() == self.id()) continue;
            Vec3 in = ship.toShip(world);
            if (in != null) out.add(BlockPos.containing(in));
        }
        return out;
    }
}
