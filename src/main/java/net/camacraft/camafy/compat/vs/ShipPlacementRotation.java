package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The rotation an item use on a Valkyrien Skies ship's block places things by (patch {@code ship_placement_rotation},
 * 0.1.143; mixin {@code vs.UseOnContextShipRotationMixin}).
 *
 * <p><b>Why:</b> {@code UseOnContext.getRotation()} is the player's yaw in the world, and a ship's blocks live in the
 * shipyard, where the ship's own heading is zero. VS turns the player into the ship's frame for a block item's
 * placement state ({@code PlayerUtil.transformPlayerTemporarily} round {@code BlockItem.getPlacementState}), so
 * {@code getHorizontalDirection}, the nearest looking directions and a sign's or banner's rotation come out in ship
 * space there. An item that reads {@code getRotation()} on its own (Vanilla Backport's cushions, placed as an entity
 * facing {@code Direction.fromYRot(getRotation())}; Supplementaries' sign posts, hat stands and mob containers) gets the
 * world yaw, and on a ship turned 90 degrees its cushion came out across the way the player faced.
 *
 * <p><b>How:</b> for a use on a block in a shipyard, when the player is not already turned into the ship's frame (VS's
 * temporary transform puts the player's position in the shipyard too), the yaw answered is the heading of the player's
 * look in the ship's own frame. A look straight along the ship's up has no heading and keeps the world yaw.
 */
public final class ShipPlacementRotation {
    public static final String PATCH = "ship_placement_rotation";

    private ShipPlacementRotation() {
    }

    /** The yaw to answer for {@code context}, or NaN to leave the game's own. */
    public static float rotation(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !Patches.isOn(PATCH) || !Ships.available()) return Float.NaN;
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (level == null || pos == null || !Ships.inShipyard(level, pos)) return Float.NaN;
        // VS's own temporary transform (a block item's placement state): the player is already in the ship's frame
        if (Ships.inShipyard(level, player.getX(), player.getY(), player.getZ())) return Float.NaN;
        ShipRef ship = Ships.managing(level, pos);
        if (ship == null) return Float.NaN;
        Vec3 look = ship.dirToShip(player.getLookAngle());
        if (look == null) return Float.NaN;
        double flat = Math.sqrt(look.x * look.x + look.z * look.z);
        if (!(flat > 1.0E-6)) return Float.NaN;
        return (float) Mth.wrapDegrees(Math.toDegrees(Math.atan2(-look.x, look.z)));
    }
}
