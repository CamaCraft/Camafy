package net.camacraft.camafy.mixin.client.pingwheel;

import net.camacraft.camafy.client.compat.pingwheel.PingWaypoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A ping's waypoint ({@link PingWaypoints}) is on Xaero's minimap and World Map but not in the world, where Ping Wheel
 * draws its own marker (0.1.164): the reader behind Xaero's in-world marks answers that it is hidden. The maps have
 * readers of their own. Plain Mixin, by name, only with Xaero's Minimap; {@code -Dcamafy.pingWaypoints=false} leaves
 * it out.
 */
@Pseudo
@Mixin(targets = "xaero.hud.minimap.waypoint.render.world.WaypointWorldRenderReader", remap = false)
public abstract class XaeroWorldPingMixin {
    @Inject(method = "isHidden(Lxaero/common/minimap/waypoints/Waypoint;Lxaero/hud/minimap/waypoint/render/world/WaypointWorldRenderContext;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$pingWheelDrawsIt(@Coerce Object waypoint, @Coerce Object context, CallbackInfoReturnable<Boolean> cir) {
        if (PingWaypoints.drawnByPingWheel(waypoint)) cir.setReturnValue(true);
    }
}
