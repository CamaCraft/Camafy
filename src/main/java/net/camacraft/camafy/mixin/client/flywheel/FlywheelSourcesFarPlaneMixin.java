package net.camacraft.camafy.mixin.client.flywheel;

import net.camacraft.camafy.client.render.FlywheelFarPlane;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Flywheel's fragment shader sources are read through {@link FlywheelFarPlane}, which lets its translucent pass work a
 * distance back from a depth where the game has no far plane (VS Genesis: the translucent blocks of Create contraptions
 * were not drawn). On the resource manager and not on Flywheel's loader, so the source is repaired whichever pack it
 * comes from (Colorful Lighting replaces that file with its own) and whatever in Flywheel reads it. Other resources pass
 * untouched: the check is the namespace and the file's ending. Only with Flywheel 1.0.x ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.87
 */
@Mixin(MultiPackResourceManager.class)
public abstract class FlywheelSourcesFarPlaneMixin {
    @Inject(method = "getResource(Lnet/minecraft/resources/ResourceLocation;)Ljava/util/Optional;", at = @At("RETURN"), cancellable = true, require = 0)
    private void camafy$repairFlywheelSource(ResourceLocation location, CallbackInfoReturnable<Optional<Resource>> cir) {
        if (!FlywheelFarPlane.concerns(location)) return;
        Optional<Resource> found = cir.getReturnValue();
        if (found != null && found.isPresent()) cir.setReturnValue(Optional.of(FlywheelFarPlane.repaired(found.get())));
    }

    @Inject(method = "listResources(Ljava/lang/String;Ljava/util/function/Predicate;)Ljava/util/Map;", at = @At("RETURN"), cancellable = true, require = 0)
    private void camafy$repairFlywheelSources(String path, Predicate<ResourceLocation> filter, CallbackInfoReturnable<Map<ResourceLocation, Resource>> cir) {
        Map<ResourceLocation, Resource> found = cir.getReturnValue();
        if (found == null || found.isEmpty()) return;
        Map<ResourceLocation, Resource> repaired = FlywheelFarPlane.repaired(found);
        if (repaired != found) cir.setReturnValue(repaired);
    }
}
