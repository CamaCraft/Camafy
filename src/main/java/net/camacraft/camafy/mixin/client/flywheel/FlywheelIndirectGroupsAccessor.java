package net.camacraft.camafy.mixin.client.flywheel;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** What Flywheel's indirect backend holds, by instance type ({@link FlywheelDrawStagesMixin}). */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.indirect.IndirectDrawManager", remap = false)
public interface FlywheelIndirectGroupsAccessor {
    @Accessor(value = "cullingGroups", remap = false)
    Map<?, ?> camafy$cullingGroups();
}
