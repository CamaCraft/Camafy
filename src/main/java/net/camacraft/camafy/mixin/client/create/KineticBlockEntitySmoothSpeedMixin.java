package net.camacraft.camafy.mixin.client.create;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.camacraft.camafy.client.create.SmoothKineticSpeeds;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Create part's new speed from the server tells {@link SmoothKineticSpeeds} its network's speeds changed, so every part
 * of it keeps its drawn angle ({@code render.smoothKineticSpeedChanges}; Create 6.0.x only). Plain Mixin, client.
 */
@Mixin(value = KineticBlockEntity.class, remap = false)
public abstract class KineticBlockEntitySmoothSpeedMixin {

    @Unique
    private float camafy$speedBefore;
    @Unique
    private Long camafy$networkBefore;

    @Inject(method = "read", at = @At("HEAD"), require = 0)
    private void camafy$before(CompoundTag compound, boolean clientPacket, CallbackInfo ci) {
        KineticBlockEntity self = (KineticBlockEntity) (Object) this;
        camafy$speedBefore = self.getSpeed();
        camafy$networkBefore = self.network;
    }

    @Inject(method = "read", at = @At("RETURN"), require = 0)
    private void camafy$after(CompoundTag compound, boolean clientPacket, CallbackInfo ci) {
        KineticBlockEntity self = (KineticBlockEntity) (Object) this;
        if (!clientPacket || self.getLevel() == null || !self.getLevel().isClientSide) return;
        if (camafy$networkBefore == null || !camafy$networkBefore.equals(self.network)) return;
        SmoothKineticSpeeds.speedChanged(self.getLevel(), self.network, camafy$speedBefore, self.getSpeed());
    }
}
