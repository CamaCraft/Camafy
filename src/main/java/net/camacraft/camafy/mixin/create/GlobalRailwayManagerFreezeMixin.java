package net.camacraft.camafy.mixin.create;

import com.simibubi.create.content.trains.GlobalRailwayManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create's trains stand still while the game doesn't run normally ({@code /tick freeze}): Create moves them from the
 * level tick event, not from entities or block entities, so vanilla's freeze alone would leave them running.
 * Only with Create 6.0.x ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.57
 */
@Mixin(value = GlobalRailwayManager.class, remap = false)
public abstract class GlobalRailwayManagerFreezeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$frozenTrains(Level level, CallbackInfo ci) {
        if (!TickRates.of(level).runsNormally()) ci.cancel();
    }
}
