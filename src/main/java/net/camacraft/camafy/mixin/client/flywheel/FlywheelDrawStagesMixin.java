package net.camacraft.camafy.mixin.client.flywheel;

import dev.engine_room.flywheel.backend.engine.AbstractInstancer;
import dev.engine_room.flywheel.backend.engine.DrawManager;
import net.camacraft.camafy.client.render.FlywheelDrawStages;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The second pass Create: Propulsion asks of Flywheel in every frame is left out while it has nothing of its own to draw
 * ({@link FlywheelDrawStages}). Only with Create: Propulsion and Flywheel 1.0.x ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.170
 */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.EngineImpl", remap = false)
public abstract class FlywheelDrawStagesMixin {

    @Shadow(remap = false)
    @Final
    private DrawManager<? extends AbstractInstancer<?>> drawManager;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$noEmptySecondPass(CallbackInfo ci) {
        if (drawManager instanceof FlywheelIndirectGroupsAccessor indirect && FlywheelDrawStages.nothingToDraw(indirect.camafy$cullingGroups())) ci.cancel();
    }
}
