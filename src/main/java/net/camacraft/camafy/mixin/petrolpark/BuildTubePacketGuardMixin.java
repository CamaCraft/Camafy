package net.camacraft.camafy.mixin.petrolpark;

import net.camacraft.camafy.compat.petrolpark.TubeGuard;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Patch {@code pneumatic_tube_guard}: the message that lays a tube ({@link TubeGuard}). */
@Pseudo
@Mixin(targets = "com.petrolpark.compat.create.core.tube.BuildTubePacket", remap = false)
public abstract class BuildTubePacketGuardMixin {
    @Unique
    @Nullable
    private List<Vec3> camafy$points;

    @ModifyArg(method = "<init>(Lnet/minecraft/network/FriendlyByteBuf;)V", index = 0, require = 0, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/petrolpark/util/NetworkHelper;readList(Lnet/minecraft/network/FriendlyByteBuf;Ljava/util/function/Function;)Ljava/util/List;"))
    private FriendlyByteBuf camafy$readingPoints(FriendlyByteBuf message) {
        TubeGuard.reading();
        return message;
    }

    @Inject(method = "<init>(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("RETURN"), require = 0, remap = false)
    private void camafy$readPoints(CallbackInfo ci) {
        camafy$points = TubeGuard.read();
    }

    @Redirect(method = "handle", require = 0, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraftforge/network/NetworkEvent$Context;enqueueWork(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> camafy$onlyNearThePlayer(NetworkEvent.Context context, Runnable lay) {
        return context.enqueueWork(() -> {
            if (TubeGuard.near(context.getSender(), camafy$points)) lay.run();
        });
    }
}
