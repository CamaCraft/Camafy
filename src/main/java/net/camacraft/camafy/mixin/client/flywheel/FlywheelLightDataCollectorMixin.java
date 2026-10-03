package net.camacraft.camafy.mixin.client.flywheel;

import net.camacraft.camafy.client.render.FlywheelLightSections;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Flywheel 1.0's light-section collection reads its solid bits a section at a time ({@link FlywheelLightSections},
 * switch {@code render.flywheelFastLightSections}). Only with Flywheel 1.0.x ({@code CamafyMixinPlugin}); Camafy's
 * code has no Flywheel on its classpath, hence the target by name.
 */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.LightDataCollector", remap = false)
public abstract class FlywheelLightDataCollectorMixin {

    @Shadow(remap = false)
    @Final
    protected LevelAccessor level;

    @Inject(method = "collectSolidData(JJ)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$collectSolidBySection(long ptr, long section, CallbackInfo ci) {
        if (FlywheelLightSections.collectSolid(level, ptr, section)) ci.cancel();
    }
}
