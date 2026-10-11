package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.liquid.DripLandings;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TextureSheetParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A coat's drip ({@link DripLandings}) lands in its own colour instead of vanilla's untinted water splash: on the
 * tick it touches the ground, a marked falling drip is removed and its landing drop made in the drip's colour, and
 * vanilla's own landing ({@code level.addParticle(landParticle, ...)}) is skipped. Any other drip lands as vanilla's.
 */
@Mixin(targets = "net.minecraft.client.particle.DripParticle$FallAndLandParticle")
public abstract class DripLandColourMixin extends TextureSheetParticle {
    protected DripLandColourMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(method = "postMoveUpdate", at = @At("HEAD"), cancellable = true)
    private void camafy$landInTheDripsColour(CallbackInfo ci) {
        if (!this.onGround) return;
        Boolean thick = DripLandings.take(this);
        if (thick == null) return;
        this.remove();
        DripLandings.land(thick, this.x, this.y, this.z, this.rCol, this.gCol, this.bCol);
        ci.cancel();
    }
}
