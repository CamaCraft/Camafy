package net.camacraft.camafy.mixin.client.vs;

import net.camacraft.camafy.client.vs.GlidesAboard;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The goal of a minecart's glide moves on with the ship the minecart stands on ({@link GlidesAboard}). */
@Mixin(AbstractMinecart.class)
public abstract class MinecartGlideAboardMixin implements GlidesAboard {
    @Shadow
    private int lSteps;
    @Shadow
    private double lx;
    @Shadow
    private double ly;
    @Shadow
    private double lz;
    @Shadow
    private double lyr;

    @Unique
    private long camafy$glidesOn = ShipRef.NO_ID;
    @Unique
    @Nullable
    private Vec3 camafy$goal;
    @Unique
    private double camafy$goalYaw;

    @Override
    public void camafy$glideAboard(long ship, Vec3 spot, double yaw) {
        camafy$glidesOn = ship;
        camafy$goal = spot;
        camafy$goalYaw = yaw;
    }

    /** Whoever sets a goal means one in the world, until told otherwise. */
    @Inject(method = "lerpTo", at = @At("HEAD"))
    private void camafy$anotherGoal(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport, CallbackInfo ci) {
        camafy$goal = null;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void camafy$theGoalMovesOn(CallbackInfo ci) {
        if (camafy$goal == null) return;
        ShipRef ship = lSteps <= 0 ? null : Ships.byId(((Entity) (Object) this).level(), camafy$glidesOn);
        Vec3 at = ship == null ? null : ship.toWorld(camafy$goal);
        if (at == null) {
            camafy$goal = null;
            return;
        }
        lx = at.x;
        ly = at.y;
        lz = at.z;
        double yaw = ship.yawToWorld(camafy$goalYaw);
        if (!Double.isNaN(yaw)) lyr = yaw;
    }
}
