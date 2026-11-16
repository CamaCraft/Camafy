package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.carryon.CarryOn;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * Patch {@code thirst_carry_on} (0.1.111): a player carrying a block or a mob with Carry On has both arms full and
 * doesn't drink water by hand. Thirst Was Taken 1.4's server drinks whatever {@code DrinkByHandMessage} a client sends
 * without looking at the hands (its client checks them, and a Carry On carry leaves the hand slots empty), so the
 * message is dropped here, before the drink, its sound and its purity effects, while the sender carries something.
 * Plain Mixin, by name ({@code @Pseudo}, {@code require = 0}); applied with Thirst Was Taken and Carry On only
 * ({@code CamafyMixinPlugin}), not with {@code -Dcamafy.thirstCarryOn=false}.
 */
@Pseudo
@Mixin(targets = "dev.ghen.thirst.foundation.network.message.DrinkByHandMessage", remap = false)
public abstract class DrinkByHandMessageCarryMixin {

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$notWhileCarrying(@Coerce Object message, Supplier<NetworkEvent.Context> context, CallbackInfo ci) {
        NetworkEvent.Context ctx = context.get();
        ServerPlayer sender = ctx.getSender();
        if (sender != null && CarryOn.isCarrying(sender)) {
            ctx.setPacketHandled(true);
            ci.cancel();
        }
    }
}
