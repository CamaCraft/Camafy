package net.camacraft.camafy.mixin.carryon;

import net.camacraft.camafy.compat.carryon.CarryOnShips;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * How far something is from a player on a ship ({@link CarryOnShips#distanceSqr}). Optional ({@code require = 0}): were it
 * missing, only fast ships would notice, while a failure would take {@link PickupHandlerMatchMixin}'s rules with it.
 */
@Pseudo
@Mixin(targets = "tschipp.carryon.common.carry.PickupHandler", remap = false)
public abstract class PickupHandlerShipMixin {
    @Redirect(method = "isInDistance", remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/server/level/ServerPlayer;m_20238_(Lnet/minecraft/world/phys/Vec3;)D"))
    private static double camafy$fromWhereItStandsAboard(ServerPlayer player, Vec3 to) {
        return CarryOnShips.distanceSqr(player, to);
    }
}
