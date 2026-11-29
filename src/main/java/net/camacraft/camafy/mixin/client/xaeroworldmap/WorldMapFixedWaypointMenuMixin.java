package net.camacraft.camafy.mixin.client.xaeroworldmap;

import net.camacraft.camafy.client.compat.xaero.XaeroWaypoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;

/**
 * World Map's waypoint side menu doesn't list the waypoints of a fixed origin ({@link XaeroWaypoints#fixed}: the
 * server's map markers; 0.1.137): World Map builds the menu's list from the waypoints it draws on the map whenever they
 * change, and they are taken out of that list just before the menu filters it; the map itself still draws them. Plain
 * Mixin, by name ({@code @Pseudo}), client only, applied only with Xaero's World Map ({@code CamafyMixinPlugin};
 * {@code -Dcamafy.xaeroFixedMarkers=false} leaves it out).
 */
@Pseudo
@Mixin(targets = "xaero.map.mods.SupportXaeroMinimap", remap = false)
public abstract class WorldMapFixedWaypointMenuMixin {
    @Shadow(remap = false)
    private ArrayList<?> waypointsSorted;

    @Inject(method = "checkWaypoints", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lxaero/map/mods/gui/WaypointMenuRenderer;updateFilteredList()V", remap = false))
    private void camafy$unlistFixed(CallbackInfo ci) {
        if (waypointsSorted != null) waypointsSorted.removeIf(XaeroWaypoints::isFixedWrapper);
    }
}
