package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ShipCarryVs;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.valkyrienskies.core.internal.world.VsiPlayer;
import org.valkyrienskies.mod.common.networking.PacketPlayerShipMotion;
import org.valkyrienskies.mod.common.networking.VSGamePackets;
import org.valkyrienskies.mod.common.util.MinecraftPlayer;

/**
 * Valkyrien Skies 2.4.11 takes in a client's word on the ship it is aboard and where on it, and does not count it as being
 * aboard: 25 ticks after the server's own copy of the player last touched the ship they were off it ({@link ShipCarryVs#told}).
 */
@Mixin(value = VSGamePackets.class, remap = false)
public abstract class PlayerShipMotionWordMixin {
    @Inject(method = "registerHandlers$lambda$11$lambda$8", at = @At("TAIL"), remap = false)
    private static void camafy$told(PacketPlayerShipMotion motion, VsiPlayer sender, CallbackInfoReturnable<?> cir) {
        if (!(sender instanceof MinecraftPlayer p) || !(p.getPlayer() instanceof ServerPlayer player)) return;
        long ship = motion.getShipID();
        if (player.server.isSameThread()) ShipCarryVs.told(player, ship);
        else player.server.execute(() -> ShipCarryVs.told(player, ship)); // (Valkyrien Skies' own way: ahead of the move that follows it)
    }
}
