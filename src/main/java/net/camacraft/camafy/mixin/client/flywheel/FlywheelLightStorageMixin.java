package net.camacraft.camafy.mixin.client.flywheel;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.client.render.FlywheelLightSections;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;

/**
 * Flywheel 1.0 collects a tracked light section that a neighbouring section's light update dragged in by reading just
 * the border cells that can have changed ({@link FlywheelLightSections#refreshBorderOnly}, switch
 * {@code render.flywheelFastLightSections}). Only with Flywheel 1.0.x ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.LightStorage", remap = false)
public abstract class FlywheelLightStorageMixin {

    @Shadow(remap = false)
    @Final
    private LevelAccessor level;

    @Shadow(remap = false)
    @Final
    private Long2IntMap section2ArenaIndex;

    @Shadow(remap = false)
    @Final
    private BitSet changed;

    @Shadow(remap = false)
    @Final
    private LongSet updatedSections;

    @Inject(method = "collectSection(J)V", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$refreshBorderOnly(long section, CallbackInfo ci) {
        if (FlywheelLightSections.refreshBorderOnly(this, level, section2ArenaIndex, changed, updatedSections, section)) ci.cancel();
    }
}
