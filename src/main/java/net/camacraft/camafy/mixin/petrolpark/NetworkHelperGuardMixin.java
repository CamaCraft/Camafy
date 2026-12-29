package net.camacraft.camafy.mixin.petrolpark;

import net.camacraft.camafy.compat.petrolpark.TubeGuard;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Function;

/** Patch {@code pneumatic_tube_guard}: no room is made for more entries than a message can hold ({@link TubeGuard#listSize}). */
@Pseudo
@Mixin(targets = "com.petrolpark.util.NetworkHelper", remap = false)
public abstract class NetworkHelperGuardMixin {
    @ModifyVariable(method = "readList", at = @At("STORE"), ordinal = 0, require = 0, remap = false)
    private static int camafy$noMoreThanSent(int size, FriendlyByteBuf message, Function<FriendlyByteBuf, ?> reader) {
        return TubeGuard.listSize(size, message);
    }
}
