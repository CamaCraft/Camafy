package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipCarryVs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Who stands on a boat or car aboard isn't sent back for touching it ({@link ShipCarryVs#blockedByBodiesAboardOnly}). */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerMoveBesideBodiesMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "isPlayerCollidingWithAnythingNew", at = @At("RETURN"), cancellable = true)
    private void camafy$notByWhatFliesAlong(LevelReader level, AABB before, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && ShipCarryVs.blockedByBodiesAboardOnly(player, level, before, x, y, z)) cir.setReturnValue(false);
    }
}
