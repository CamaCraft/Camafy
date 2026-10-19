package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.weather.ParticleDrift;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particles drift with the wind ({@link ParticleDrift}, {@code weather.particlesDriftWithWind}): as the particle
 * moves, its stored horizontal velocity is eased toward the wind's, so the next tick's move carries it. At
 * {@code Particle.move}, not {@code Particle.tick}: campfire smoke, the ash smokes (plain smoke among them) and many
 * other particles override {@code tick} whole and never reach the base one, but every one of them moves through
 * {@code move(xd, yd, zd)} (the harness's first run: forty campfire smoke particles in an 8.7 m/s wind drifted 0.0
 * blocks with the tick injection). Plain Mixin; safe off the render thread (AsyncParticles ticks particles on its
 * own threads).
 */
@Mixin(Particle.class)
public abstract class ParticleWindMixin {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;
    @Shadow protected double xd;
    @Shadow protected double zd;
    @Shadow protected float gravity;

    @Inject(method = "move(DDD)V", at = @At("HEAD"))
    private void camafy$windDrift(double dx, double dy, double dz, CallbackInfo ci) {
        ClientLevel l = level;
        if (!ParticleDrift.on(l)) return;
        double f = ParticleDrift.follow((Particle) (Object) this, l, x, y, z, gravity);
        if (f <= 0.0) return;
        double wx = ParticleDrift.windX(l, x, y, z), wz = ParticleDrift.windZ(l, x, y, z);
        xd += (wx - xd) * f;
        zd += (wz - zd) * f;
    }
}
