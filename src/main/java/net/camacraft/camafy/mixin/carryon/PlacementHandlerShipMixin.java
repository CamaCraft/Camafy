package net.camacraft.camafy.mixin.carryon;

import net.camacraft.camafy.compat.carryon.CarryOnShips;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** What Carry On sets down or drops aboard a ship ({@link CarryOnShips}). */
@Pseudo
@Mixin(targets = "tschipp.carryon.common.carry.PlacementHandler", remap = false)
public abstract class PlacementHandlerShipMixin {
    @Redirect(method = "getPlacementState", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/level/block/Block;m_5573_(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState camafy$asSeenFromTheShip(Block block, BlockPlaceContext context) {
        return CarryOnShips.placed(block, context);
    }

    @Redirect(method = {"tryPlaceBlock", "getDeathPlacementPos"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/level/Level;m_45752_(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Z"))
    private static boolean camafy$notIntoTheCrew(Level level, BlockState state, BlockPos pos, CollisionContext context) {
        return CarryOnShips.unobstructed(level, state, pos, context);
    }

    @Inject(method = "getNearbyPositions", at = @At("HEAD"), cancellable = true, remap = false)
    private static void camafy$onItsShip(ServerPlayer player, CallbackInfoReturnable<List<BlockPos>> cir) {
        List<BlockPos> spots = CarryOnShips.spots(player);
        if (spots != null) cir.setReturnValue(spots);
    }

    @Inject(method = "getDeathPlacementPos", at = @At("RETURN"), cancellable = true, remap = false)
    private static void camafy$onlyWhereItMayStand(BlockState state, ServerPlayer player, CallbackInfoReturnable<BlockPos> cir) {
        BlockPos pos = cir.getReturnValue();
        if (pos != null && !CarryOnShips.mayLeave(player, pos)) cir.setReturnValue(null);
    }

    @Redirect(method = "dropAsItem", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"))
    private static boolean camafy$ontoItsShip(Level level, Entity item, ServerPlayer player) {
        CarryOnShips.ontoTheShip(item, player);
        return level.addFreshEntity(item);
    }

    @Inject(method = "getEntityDropPos", at = @At("HEAD"), cancellable = true, remap = false)
    private static void camafy$mobOnItsShip(Entity carried, ServerPlayer player, CallbackInfoReturnable<Vec3> cir) {
        Vec3 spot = CarryOnShips.spot(carried, player);
        if (spot != null) cir.setReturnValue(spot);
    }
}
