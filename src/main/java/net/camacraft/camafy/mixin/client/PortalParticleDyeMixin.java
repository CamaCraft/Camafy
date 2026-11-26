package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.portal.DyedPortalsClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.PortalParticle;
import net.minecraft.client.particle.TextureSheetParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code dyed_portals}: a portal particle that starts inside a dyed nether portal block takes the portal's dye
 * instead of the game's purple, with the same random brightness the game gives it (the game sets blue to that
 * brightness). Particles anywhere else (an enderman's, an ender chest's, crying obsidian's) are left alone. An
 * {@code @Inject} at the constructor's end, so it stacks with any other mod's.
 */
@Mixin(PortalParticle.class)
public abstract class PortalParticleDyeMixin extends TextureSheetParticle {
    protected PortalParticleDyeMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDD)V", at = @At("TAIL"))
    private void camafy$dyedPortalColour(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, CallbackInfo ci) {
        float[] colour = DyedPortalsClient.particleColourAt(x, y, z);
        if (colour == null) return;
        float brightness = this.bCol;
        this.rCol = brightness * colour[0];
        this.gCol = brightness * colour[1];
        this.bCol = brightness * colour[2];
    }
}
