package net.camacraft.camafy.mixin.client.xaeroworldmap;

import net.camacraft.camafy.client.compat.xaero.XaeroWaypoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Set;

/**
 * World Map's right-click menu on a waypoint of a fixed origin ({@link XaeroWaypoints#fixed}: the server's map
 * markers; 0.1.137) keeps its name, coordinates, teleport and share, and loses edit, disable and delete (World Map
 * 1.47's options 3, 6 and 7; the waypoint itself refuses to be deleted or disabled either way,
 * {@code mixin.client.xaero.XaeroFixedWaypointMixin}). Plain Mixin, by name ({@code @Pseudo}); World Map's types are
 * taken as {@code Object} ({@code @Coerce}). Client only, applied only with Xaero's World Map
 * ({@code CamafyMixinPlugin}; {@code -Dcamafy.xaeroFixedMarkers=false} leaves it out).
 */
@Pseudo
@Mixin(targets = "xaero.map.mods.gui.WaypointReader", remap = false)
public abstract class WorldMapFixedWaypointOptionsMixin {
    private static final Set<String> camafy$CHANGING = Set.of(
            "xaero.map.mods.gui.WaypointReader$3", "xaero.map.mods.gui.WaypointReader$6", "xaero.map.mods.gui.WaypointReader$7");

    @Inject(method = "getRightClickOptions(Lxaero/map/mods/gui/Waypoint;Lxaero/map/gui/IRightClickableElement;)Ljava/util/ArrayList;",
            at = @At("RETURN"), remap = false, require = 0)
    private void camafy$readOnlyFixed(@Coerce Object waypoint, @Coerce Object target, CallbackInfoReturnable<ArrayList<?>> cir) {
        ArrayList<?> options = cir.getReturnValue();
        if (options != null && XaeroWaypoints.isFixedWrapper(waypoint)) options.removeIf(o -> o != null && camafy$CHANGING.contains(o.getClass().getName()));
    }
}
