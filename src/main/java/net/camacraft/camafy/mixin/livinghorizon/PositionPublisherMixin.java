package net.camacraft.camafy.mixin.livinghorizon;

import net.camacraft.camafy.compat.livinghorizon.FarPlayers;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Set;

/** Living Horizon's server side, which sends the players' places to the clients; see {@link FarPlayers}. */
@Pseudo
@Mixin(targets = "fr.clixmods.livinghorizon.track.PositionPublisher", remap = false)
public abstract class PositionPublisherMixin {
    @Shadow(remap = false)
    @Final
    private Set<String> hidden;

    @Inject(method = "update", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$leaveOutVanished(List<ServerPlayer> online, @Coerce Object config, CallbackInfo ci) {
        FarPlayers.leaveOut(online, hidden);
    }

    @Redirect(method = "mountOf", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;toString()Ljava/lang/String;", remap = false))
    private String camafy$onlyItsLooks(CompoundTag saved) {
        return FarPlayers.looks(saved).toString();
    }
}
