package net.camacraft.camafy.mixin.client.flywheel;

import net.camacraft.camafy.client.render.FlywheelLightSections;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Flywheel 1.0's light-section collection reads its solid bits a section at a time ({@link FlywheelLightSections},
 * switch {@code render.flywheelFastLightSections}), and (0.1.37) a section only Camafy's instanced ships read is
 * collected for just the cells round the ships' blocks ({@link FlywheelLightSections#collectShipCells}, switch
 * {@code valkyrienSkies.instancedShipsOwnLightOnly}). Only with Flywheel 1.0.x ({@code CamafyMixinPlugin}); the target
 * by name, as when Camafy's build had no Flywheel.
 */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.LightDataCollector", remap = false)
public abstract class FlywheelLightDataCollectorMixin {

    @Shadow(remap = false)
    @Final
    protected LevelAccessor level;

    @Shadow(remap = false)
    @Final
    protected LayerLightEventListener skyLayerListener;

    @Shadow(remap = false)
    @Final
    protected LayerLightEventListener blockLayerListener;

    @Inject(method = "collectSolidData(JJ)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$collectSolidBySection(long ptr, long section, CallbackInfo ci) {
        if (FlywheelLightSections.collectSolid(level, ptr, section)) ci.cancel();
    }

    @Inject(method = "collectSection(JJ)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$collectShipCells(long ptr, long section, CallbackInfo ci) {
        if (FlywheelLightSections.collectShipCells(level, skyLayerListener, blockLayerListener, ptr, section)) ci.cancel();
    }
}
