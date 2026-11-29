package net.camacraft.camafy.mixin.client.xaero;

import net.camacraft.camafy.client.compat.xaero.XaeroWaypoints;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A waypoint of a fixed origin ({@link XaeroWaypoints#fixed}: the server's map markers) can't be deleted or disabled
 * (0.1.137): Xaero's Minimap marks a third-party waypoint deleted or disabled on the waypoint itself, from its waypoint
 * menu, World Map's right-click menu and keys, and when it reads back what was saved of an origin; for one of a fixed
 * origin the mark is not set. Plain Mixin, by name ({@code @Pseudo}), client only, applied only with Xaero's Minimap
 * ({@code CamafyMixinPlugin}; {@code -Dcamafy.xaeroFixedMarkers=false} leaves it out).
 */
@Pseudo
@Mixin(targets = "xaero.common.minimap.waypoints.Waypoint", remap = false)
public abstract class XaeroFixedWaypointMixin {
    @Shadow(remap = false)
    private ResourceLocation thirdPartyOrigin;

    @Inject(method = "setThirdPartyDeleted(Z)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$keepFixed(boolean deleted, CallbackInfo ci) {
        if (deleted && XaeroWaypoints.isFixed(thirdPartyOrigin)) ci.cancel();
    }

    @Inject(method = "setDisabled(Z)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$keepFixedOn(boolean disabled, CallbackInfo ci) {
        if (disabled && XaeroWaypoints.isFixed(thirdPartyOrigin)) ci.cancel();
    }

    @Inject(method = "setDisabled(Ljava/lang/Boolean;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$keepFixedOnBoxed(Boolean disabled, CallbackInfo ci) {
        if (Boolean.TRUE.equals(disabled) && XaeroWaypoints.isFixed(thirdPartyOrigin)) ci.cancel();
    }
}
