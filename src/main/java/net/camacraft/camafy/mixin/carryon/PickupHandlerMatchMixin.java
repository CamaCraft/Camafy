package net.camacraft.camafy.mixin.carryon;

import net.camacraft.camafy.compat.matchswitches.MatchSwitches;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Carry On picks up nothing for a player a host refuses it ({@code carryon:pickup}, {@link MatchSwitches}): Carry On
 * 2.1's server decides every pickup in {@code PickupHandler.tryPickUpBlock} and {@code tryPickupEntity}. Plain Mixin,
 * by name ({@code @Pseudo}), optional; applied only with Carry On and not with {@code -Dcamafy.carryOnRules=false}
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "tschipp.carryon.common.carry.PickupHandler", remap = false)
public abstract class PickupHandlerMatchMixin {

    @Inject(method = "tryPickUpBlock", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$noBlock(ServerPlayer player, BlockPos pos, Level level, BiFunction<BlockState, BlockPos, Boolean> callback,
                                       CallbackInfoReturnable<Boolean> cir) {
        if (MatchSwitches.refused(player, MatchSwitches.CARRY)) cir.setReturnValue(false);
    }

    @Inject(method = "tryPickupEntity", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$noEntity(ServerPlayer player, Entity entity, Function<Entity, Boolean> callback, CallbackInfoReturnable<Boolean> cir) {
        if (MatchSwitches.refused(player, MatchSwitches.CARRY)) cir.setReturnValue(false);
    }
}
