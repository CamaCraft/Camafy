package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.thirst.purity.HandDrinkGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * Patch {@code thirst_drink_reach} (0.1.154): Thirst Was Taken 1.4's server drinks at whatever block position a
 * {@code DrinkByHandMessage} names, reading the liquid there with a loading call: a client that is not ours could
 * name a block thousands of blocks away and have the server load or generate its chunk, or drink from water it
 * cannot reach. The message is dropped here unless the block is loaded and within the sender's reach
 * ({@link HandDrinkGuard}). Plain Mixin, by name ({@code @Pseudo}, {@code require = 0}); applied with Thirst Was Taken
 * only ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "dev.ghen.thirst.foundation.network.message.DrinkByHandMessage", remap = false)
public abstract class DrinkByHandMessageReachMixin {
    @Shadow(remap = false)
    public BlockPos pos;

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$onlyWithinReach(@Coerce Object message, Supplier<NetworkEvent.Context> context, CallbackInfo ci) {
        NetworkEvent.Context ctx = context.get();
        ServerPlayer sender = ctx.getSender();
        if (sender == null) return;
        BlockPos at = ((DrinkByHandMessageReachMixin) message).pos;
        if (!HandDrinkGuard.mayDrinkAt(sender, at)) {
            ctx.setPacketHandled(true);
            ci.cancel();
        }
    }
}
